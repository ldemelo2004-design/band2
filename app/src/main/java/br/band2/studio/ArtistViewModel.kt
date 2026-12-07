package br.band2.studio

import android.app.Application
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.io.*
import java.util.UUID
import java.util.Locale
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import org.json.JSONObject
import org.json.JSONArray

internal class ArtistViewModel(app: Application): AndroidViewModel(app) {
    private val context=app
    var page by mutableStateOf("Create")
    var status by mutableStateOf("Import an instrumental to start.")
    var busy by mutableStateOf(false)
    var recording by mutableStateOf(false)
    var filename by mutableStateOf("")
    var direction by mutableStateOf("Automatic")
    var request by mutableStateOf("")
    var advice by mutableStateOf("")
    var bpm by mutableStateOf(120.0)
    var key by mutableStateOf("Unknown")
    var duration by mutableStateOf(0.0)
    var waveform by mutableStateOf<List<Float>>(emptyList())
    var plan by mutableStateOf<ArtistPlan?>(null)
    var peak by mutableStateOf(0f)
    var seconds by mutableStateOf(0.0)
    var monitor by mutableStateOf(.45f)
    var isolation by mutableStateOf(.85f)
    var quality by mutableStateOf("")
    var projects by mutableStateOf<List<File>>(emptyList())
    var playing by mutableStateOf(false)
    var takeDir by mutableStateOf<File?>(null)
    var mixFile by mutableStateOf<File?>(null)
    var renderCurrent by mutableStateOf(false)
    var previousPlan by mutableStateOf<ArtistPlan?>(null)
    private var project:File?=null
    private var beat:FloatArray?=null
    private var analysis:AudioEngine.Analysis?=null
    private var features:MusicFeatures.Result?=null
    private var capture:ZeroBleedCapture?=null
    private var player:MediaPlayer?=null
    private var task:Job?=null
    private var inference=false
    private var recordingJob=false
    @Volatile private var cancelRequested=false
    private val base=File(app.filesDir,"artist-projects").apply{mkdirs()}
    init { refresh() }
    fun refresh(){projects=base.listFiles{f -> f.isDirectory && File(f,"project.json").isFile}?.sortedByDescending{it.lastModified()} ?: emptyList()}
    private fun execute(label:String, work:suspend CoroutineScope.()->Unit){
        if(busy||aiBusy)return
        stopPlayback();busy=true;cancelRequested=false;status=label
        task=viewModelScope.launch {
            try { work(); }
            catch(e:CancellationException){status="Operation cancelled."}
            catch(e:OutOfMemoryError){status="Not enough memory. Close other apps and retry."}
            catch(e:Exception){status="Error: "+(e.message?:e.javaClass.simpleName)}
            finally{busy=false;recording=false;inference=false;recordingJob=false}
        }
    }
    fun cancel(){if(aiBusy){cancelAI();return};if(recording){capture?.stop();status="Finishing take…";return};if(inference){cancelRequested=true;LocalAI.cancel();status="Cancelling model…"}else if(busy&&recordingJob){cancelRequested=true;status="Finishing current recovery stage — raw take retained."}else if(busy){task?.cancel()}}
    fun onBackground(){if(recording)capture?.stop();stopPlayback()}
    private fun wave(a:FloatArray):List<Float> = (0 until 96).map { i -> val from=i*a.size/96; val to=(i+1)*a.size/96; var p=0f;for(j in from until to) p=maxOf(p,kotlin.math.abs(a[j]));p }
    fun importBeat(uri:Uri){
        execute("Reading instrumental…"){
            val dir=File(base,UUID.randomUUID().toString()).apply{mkdirs()}
            val name=withContext(Dispatchers.IO){
                val n=context.contentResolver.query(uri,null,null,null,null)?.use{c->if(c.moveToFirst()){val idx=c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);if(idx>=0)c.getString(idx) else null}else null} ?: "Instrumental"
                val ext=n.substringAfterLast('.',"audio").takeIf{it.matches(Regex("[A-Za-z0-9]{1,8}"))}?:"audio"
                val file=File(dir,"original.$ext")
                context.contentResolver.openInputStream(uri)?.use{src->file.outputStream().use{out->val buf=ByteArray(65536);var total=0L;while(true){ensureActive();val k=src.read(buf);if(k<0)break;total+=k;require(total<=256L*1024*1024){"File exceeds 256 MB"};out.write(buf,0,k)}}}?:error("Cannot read the audio file.")
                n
            }
            status="Analyzing rhythm and spectrum…"
            val original=dir.listFiles()!!.first{it.name.startsWith("original.")}
            val data=withContext(Dispatchers.Default){val a=AudioIO.decode(context,Uri.fromFile(original));require(a.size>=AudioEngine.SR*3){"Choose at least three seconds of audio."};val b=AudioEngine.analyze(a,false);val f=MusicFeatures.analyze(a);b.root=f.root;b.minor=f.minor;b.keyConfidence=f.keyConfidence;Triple(a,b,f)}
            val w=withContext(Dispatchers.Default){wave(data.first)}
            project=dir;beat=data.first;analysis=data.second;features=data.third;filename=name;duration=data.first.size.toDouble()/AudioEngine.SR;bpm=data.second.bpm.takeIf{it in 60.0..200.0}?:120.0;key=if(data.third.keyConfidence>.025)data.third.key().replace("menor","Minor").replace("maior","Major") else "Uncertain • "+data.third.key().replace("menor","Minor").replace("maior","Major");waveform=w;plan=null;previousPlan=null;takeDir=null;mixFile=null;renderCurrent=false;aiStatus="";advice="";quality="";page="Create";persist();status="Analysis ready. Create a measured preset or refine it with the local AI."
        }
    }
    var aiBusy by mutableStateOf(false)
    var aiStatus by mutableStateOf("")
    private var aiJob:Job?=null
    private var aiCancelled=false
    fun generate(refine:Boolean=false){
        val a=analysis?:return;val f=features?:return
        if (busy || aiBusy) {
            return
        }
        execute("Creating measured vocal preset…") {
            val result=withContext(Dispatchers.Default){ArtistEngine.measuredPlan(a,f,bpm,ArtistEngine.defaultChoice(direction,a,f))}
            previousPlan=plan;plan=result;renderCurrent=false;page="Project";persist();status="Measured preset ready — record now or refine with AI."
        }
    }
    fun refineAI(){
        val a=analysis?:return;val f=features?:return;val owner=project?:return
        if(busy||aiBusy||recording)return
        if(!LocalAI.available(context)){status="Embedded AI unavailable. Use the measured preset.";return}
        val tempo=bpm;val style=direction;val prompt=request;aiBusy=true;aiCancelled=false;aiStatus="Preparing embedded AI…"
        aiJob=viewModelScope.launch{
            try{
                val result=withContext(Dispatchers.IO){ArtistEngine.select(context,a,f,tempo,style,prompt,object:LocalAI.Stream{
                    override fun update(text:String){}
                    override fun stage(name:String){viewModelScope.launch{if(aiBusy&&!aiCancelled)aiStatus=name}}
                })}
                if(!aiCancelled&&project==owner){previousPlan=plan;plan=result;renderCurrent=false;persist();aiStatus="AI-selected treatment ready. Reapply it to an existing take if desired."}
            }catch(e:Exception){aiStatus=if(aiCancelled)"AI cancelled. Your preset is retained." else "AI refinement failed: "+(e.message?:e.javaClass.simpleName)+". Measured preset retained."}
            catch(e:OutOfMemoryError){aiStatus="AI memory limit reached. Measured preset retained."}
            finally{aiBusy=false}
        }
    }
    fun undoPreset(){if(busy||aiBusy)return;val prior=previousPlan?:return;execute("Restoring preset revision…"){previousPlan=plan;plan=prior;renderCurrent=takeDir?.let{matchesRender(it,prior.preset)}?:false;persist();status="Previous preset restored."}}
    private fun matchesRender(dir:File,p:AudioEngine.Preset):Boolean=runCatching{File(dir,"render-preset.json").readText()==StudioDSP.json(p)&&File(dir,"mix.wav").isFile&&File(dir,"vocal.wav").isFile}.getOrDefault(false)
    fun cancelAI(){if(aiBusy){aiCancelled=true;LocalAI.cancel();aiStatus="Cancelling AI…"}}
    fun ask(){
        val question=request.trim();if(question.isEmpty()||plan==null||busy||aiBusy)return
        execute("Artist AI is reviewing your project…"){
            inference=true;advice=""
            val current=plan!!
            val result=withContext(Dispatchers.IO){LocalAI.inference(context,"You are the user's practical vocal coach. Answer in their language, concise, grounded in project data; do not claim to hear audio or execute tools. Give a short next exercise.","Beat $key, $bpm BPM. Preset ${StudioDSP.json(current.preset)}. Guidance ${current.coaching}. Measured recording report: $quality. User: ${question.take(500)}",96,object:LocalAI.Stream{override fun update(text:String){viewModelScope.launch{advice=text}}})}
            if(cancelRequested)throw CancellationException()
            advice=result;status="Guidance ready."
        }
    }
    fun playBeat(){val f=project?.listFiles()?.firstOrNull{it.name.startsWith("original.")}?:return;play(f)}
    fun playGuide(){val p=plan?:return;execute("Preparing melody guide…"){val f=withContext(Dispatchers.Default){AudioIO.write(context,"artist-guide",ArtistEngine.melody(p.notes,bpm))};play(f);status="Playing suggested melody."}}
    fun play(f:File?){if(f==null||!f.isFile||recording)return;stopPlayback();try{val mp=MediaPlayer();player=mp;mp.setDataSource(f.absolutePath);mp.setOnPreparedListener{if(player===it){it.start();playing=true}};mp.setOnCompletionListener{stopPlayback()};mp.setOnErrorListener{_,_,_->stopPlayback();status="Playback failed.";true};mp.prepareAsync()}catch(e:Exception){stopPlayback();status="Playback error: ${e.message}"}}
    fun stopPlayback(){player?.release();player=null;playing=false}
    fun startTake(){
        val b=beat?:return;val p=project?:return;val chosen=plan?:return
        execute("Calibrating — remain silent."){
            recordingJob=true;recording=true;seconds=0.0;peak=0f;quality="";mixFile=null;renderCurrent=false
            val dir=File(p,"takes/"+UUID.randomUUID()).apply{mkdirs()};takeDir=dir
            val job=ZeroBleedCapture();capture=job
            persist();val t=withContext(Dispatchers.IO){job.record(context,dir,b,monitor){stage,elapsed,level->viewModelScope.launch{if(recording){status=if(stage.contains("Calibrando"))"Calibrating — remain silent" else if(stage.contains("Prepare"))"Get ready" else "Recording — sing now";seconds=elapsed;peak=level}}}}
            recording=false;capture=null;persist();status="Recovering vocal from speaker reference…"
            recoverTake(t,chosen)
        }
    }
    fun recoverAgain(){val d=takeDir?:return;val p=plan?:return;execute("Recovering saved vocal…"){recordingJob=true;val rate=withContext(Dispatchers.IO){ZeroBleedCapture.wavRate(File(d,"microfone-original.wav"))};recoverTake(ZeroBleedCapture.Take(d,rate),p)}}
    private suspend fun recoverTake(t:ZeroBleedCapture.Take,p:ArtistPlan){
        val b=beat?:error("Beat missing");val f=features?:error("Analysis missing");val amount=isolation.toDouble()
        renderCurrent=false
        val result=withContext(Dispatchers.Default){
            val ref=ZeroBleedCapture.readResampled(t.reference,t.rate);val mic=ZeroBleedCapture.readResampled(t.raw,t.rate)
            val r=ZeroBleedDSP.recover(ref,mic,b.size,amount){cancelRequested};if(cancelRequested)throw CancellationException()
            val count=minOf(r.vocal.size,ref.size-ZeroBleedDSP.START,mic.size-ZeroBleedDSP.START-r.delay).coerceAtLeast(0)
            require(count>AudioEngine.SR/4){"Take is too short."}
            val clean=r.vocal.copyOf(count); val a=AudioEngine.analyze(clean);a.root=f.root;a.minor=f.minor
            if(cancelRequested)throw CancellationException();val wet=AudioEngine.process(StudioDSP.tune(clean,a,.45),p.preset);if(cancelRequested)throw CancellationException()
            val mix=StudioDSP.mix(wet,b,.85,.65)
            fun write(name:String,data:FloatArray){val tmp=File(t.directory,name+".tmp");tmp.outputStream().buffered().use{AudioEngine.wav(it,data)};require(tmp.renameTo(File(t.directory,name))){"Could not save $name"}}
            File(t.directory,"render-preset.json").delete();write("isolated.wav",clean);write("vocal.wav",wet);write("mix.wav",mix);File(t.directory,"render-preset.json").writeText(StudioDSP.json(p.preset))
            val pitch=a.notes.size;val range=if(pitch>0) "Pitch range: MIDI ${a.notes.minOf{it.midi}}–${a.notes.maxOf{it.midi}}." else "No stable pitch segments detected.";val report=String.format(Locale.US,"Calibration reduction %.1f dB; estimated delay %.1f ms; clipped %.2f%%; detected note segments %d. %s %s",r.erle,1000.0*r.delay/AudioEngine.SR,r.clipped*100,pitch,range,if(r.reliable)"Calibration filter passed; listen for residual leakage." else "Isolation not validated; raw recording retained.")
            File(t.directory,"report.txt").writeText(report);report
        }
        quality=result;mixFile=File(t.directory,"mix.wav");renderCurrent=true;persist();status="Take rendered. Listen and compare before exporting."
    }
    fun exportDiagnostic(uri:Uri){if(busy||aiBusy)return;val report="BAND2 1.1.0-redemption\nDevice: "+android.os.Build.MODEL+"\nAndroid: "+android.os.Build.VERSION.RELEASE+"\n"+LocalAI.diagnostics(context)+"\nInference timing: "+LocalAI.lastTiming+"\nAudio engine: 22050 Hz mono production; original stereo file retained.\n";execute("Exporting diagnostic…"){withContext(Dispatchers.IO){val out=context.contentResolver.openOutputStream(uri,"w")?:error("Cannot open diagnostic file");out.use{it.write(report.toByteArray())}};status="Diagnostic saved."}}
    fun guideText():String=plan?.let{(if(it.ai)"AI-selected treatment" else "Measured DSP draft")+"\n"+ArtistEngine.guide(it.preset,key,bpm)}?:""
    private suspend fun persist(){val dir=project?:return;val current=plan;val o=JSONObject().put("filename",filename).put("bpm",bpm).put("key",key).put("direction",direction).put("take",takeDir?.name).put("quality",quality)
        if(current!=null){o.put("ai",current.ai);o.put("preset",JSONObject(StudioDSP.json(current.preset)));o.put("coach",current.coaching);o.put("notes",JSONArray(current.notes));o.put("lyrics",current.lyric)}
        previousPlan?.let{old->o.put("previous",JSONObject().put("preset",JSONObject(StudioDSP.json(old.preset))).put("coach",old.coaching).put("notes",JSONArray(old.notes)).put("lyrics",old.lyric).put("ai",old.ai))}
        withContext(Dispatchers.IO){val tmp=File(dir,"project.tmp");tmp.writeText(o.toString());require(tmp.renameTo(File(dir,"project.json"))){"Unable to save project"}}
        refresh()
    }
    fun open(dir:File){execute("Restoring project…"){
        val o=withContext(Dispatchers.IO){JSONObject(File(dir,"project.json").readText())};val original=dir.listFiles()?.firstOrNull{it.name.startsWith("original.")}?:error("Original audio missing")
        val data=withContext(Dispatchers.Default){val x=AudioIO.decode(context,Uri.fromFile(original));val a=AudioEngine.analyze(x,false);val f=MusicFeatures.analyze(x);a.root=f.root;a.minor=f.minor;Triple(x,a,f)}
        project=dir;beat=data.first;analysis=data.second;features=data.third;waveform=withContext(Dispatchers.Default){wave(data.first)};filename=o.getString("filename");duration=data.first.size.toDouble()/AudioEngine.SR;bpm=o.optDouble("bpm",120.0);key=o.optString("key");direction=o.optString("direction","Automatic")
        plan=o.optJSONObject("preset")?.let{val notes=o.optJSONArray("notes");ArtistPlan(StudioDSP.parse(it.toString()),o.optString("coach"),(0 until (notes?.length()?:0)).map{n->notes!!.getInt(n)},o.optString("lyrics"),o.optBoolean("ai",false))}
        previousPlan=o.optJSONObject("previous")?.let{old->val ns=old.optJSONArray("notes");ArtistPlan(StudioDSP.parse(old.getJSONObject("preset").toString()),old.optString("coach"),(0 until (ns?.length()?:0)).map{n->ns!!.getInt(n)},old.optString("lyrics"),old.optBoolean("ai",false))};takeDir=o.optString("take").takeIf{it.matches(Regex("[a-f0-9-]{36}"))}?.let{File(dir,"takes/$it")};mixFile=takeDir?.let{File(it,"mix.wav").takeIf(File::isFile)};renderCurrent=takeDir?.let{d->plan?.let{matchesRender(d,it.preset)}}?:false;quality=o.optString("quality");advice="";aiStatus="";page=if(plan==null)"Create" else "Project";status="Project restored."
    }}
    fun export(uri:Uri,zip:Boolean){if(zip&&!renderCurrent){status="Apply the current preset to the take before exporting.";return};val dir=project?:return;val text=guideText();val take=takeDir;execute("Exporting…"){withContext(Dispatchers.IO){val out=context.contentResolver.openOutputStream(uri,"w")?:error("Cannot open destination");out.use{if(!zip)it.write(text.toByteArray())else ZipOutputStream(it.buffered()).use{z->fun add(f:File){if(!f.isFile)return;z.putNextEntry(ZipEntry(f.name));f.inputStream().use{src->src.copyTo(z)};z.closeEntry()};z.putNextEntry(ZipEntry("BandLab-guide.txt"));z.write(text.toByteArray());z.closeEntry();dir.listFiles()?.filter{f->f.name.startsWith("original.")}?.forEach{f->add(f)};take?.listFiles()?.filter{f->f.isFile&&!f.name.endsWith(".tmp")}?.forEach{f->add(f)}}}};status="Export complete."}}
    override fun onCleared(){capture?.abort();aiCancelled=true;LocalAI.cancel();stopPlayback();super.onCleared()}
}
