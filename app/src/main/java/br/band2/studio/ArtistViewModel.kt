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
        if(busy)return
        stopPlayback();busy=true;cancelRequested=false;status=label
        task=viewModelScope.launch {
            try { work(); }
            catch(e:CancellationException){status="Operation cancelled."}
            catch(e:OutOfMemoryError){status="Not enough memory. Close other apps and retry."}
            catch(e:Exception){status="Error: "+(e.message?:e.javaClass.simpleName)}
            finally{busy=false;recording=false;inference=false;recordingJob=false}
        }
    }
    fun cancel(){if(recording){capture?.stop();status="Finishing take…";return};if(inference){cancelRequested=true;LocalAI.cancel();status="Cancelling model…"}else if(busy&&recordingJob){cancelRequested=true;status="Finishing current recovery stage — raw take retained."}else if(busy){task?.cancel()}}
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
            project=dir;beat=data.first;analysis=data.second;features=data.third;filename=name;duration=data.first.size.toDouble()/AudioEngine.SR;bpm=data.second.bpm.takeIf{it in 60.0..200.0}?:120.0;key=if(data.third.keyConfidence>.025)data.third.key().replace("menor","Minor").replace("maior","Major") else "Uncertain • "+data.third.key().replace("menor","Minor").replace("maior","Major");waveform=w;plan=null;takeDir=null;mixFile=null;advice="";quality="";page="Create";persist();status="Analysis ready. Review the key and tempo before generation."
        }
    }
    fun generate(refine:Boolean=false){
        val a=analysis?:return;val f=features?:return
        execute("Preparing embedded Artist AI…"){
            require(LocalAI.available(context)){"AI runtime is missing. Install the complete Artist APK."}
            inference=true
            val previous=if(refine)plan?.let{StudioDSP.json(it.preset)}?:"" else ""
            val system="You are a music producer. Output ONLY one compact JSON object in English. Schema: {name:string,preset:{highPass:number,threshold:number,ratio:number,drive:number,delayMix:number,reverbMix:number,delayMs:number},coach:string,notes:[MIDI integers],lyrics:string}. highPass 40..250 Hz, threshold -40..-5 dB, ratio 1..12, drive 0.5..2.5, delayMix/reverbMix 0..0.45, delayMs 30..1000. Choose useful values from the beat features; voice thresholds are provisional. Give 3-8 melody MIDI notes within MIDI 48..76 in the specified key. Coach must give practical singing directions. Lyrics optional original phrase. Do not invent measurements."
            val evidence="Tempo ${bpm.toInt()} BPM; key $key (candidate), root pitch class ${f.root}; low ${(f.lowRatio*100).toInt()}%, mid ${(f.midRatio*100).toInt()}%, high ${(f.highRatio*100).toInt()}%; RMS ${a.rms}; direction $direction; request ${request.take(350)}; previous $previous"
            val parsed=withContext(Dispatchers.IO){var failure:Exception?=null;var parsed:ArtistPlan?=null;for(attempt in 0..1){if(cancelRequested)throw CancellationException();val result=LocalAI.inference(context,system,evidence+if(attempt==0)"" else "\nPrevious output was invalid. Return only complete compact JSON with all keys and in-key notes.",512,object:LocalAI.Stream{override fun update(text:String){viewModelScope.launch{if(busy&&!cancelRequested)status="Artist AI generating plan…"}};override fun stage(name:String){viewModelScope.launch{if(busy&&!cancelRequested)status="Artist AI preparing or analyzing…"}}});try{parsed=ArtistEngine.plan(result,f.root,f.minor,bpm);break}catch(e:Exception){failure=e}};parsed?:throw (failure?:IllegalStateException("Invalid AI plan"))}
            if(cancelRequested)throw CancellationException()
            plan=parsed;page="Project";persist();status="AI vocal plan ready."
        }
    }
    fun ask(){
        val question=request.trim();if(question.isEmpty()||plan==null)return
        execute("Artist AI is reviewing your project…"){
            inference=true;advice=""
            val current=plan!!
            val result=withContext(Dispatchers.IO){LocalAI.inference(context,"You are the user's practical vocal coach. Answer in their language, concise, grounded in project data; do not claim to hear audio or execute tools. Give a short next exercise.","Beat $key, $bpm BPM. Preset ${StudioDSP.json(current.preset)}. Guidance ${current.coaching}. Measured recording report: $quality. User: ${question.take(500)}",220,object:LocalAI.Stream{override fun update(text:String){viewModelScope.launch{advice=text}}})}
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
            recordingJob=true;recording=true;seconds=0.0;peak=0f;quality="";mixFile=null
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
        val result=withContext(Dispatchers.Default){
            val ref=ZeroBleedCapture.readResampled(t.reference,t.rate);val mic=ZeroBleedCapture.readResampled(t.raw,t.rate)
            val r=ZeroBleedDSP.recover(ref,mic,b.size,amount);if(cancelRequested)throw CancellationException()
            val count=minOf(r.vocal.size,ref.size-ZeroBleedDSP.START,mic.size-ZeroBleedDSP.START-r.delay).coerceAtLeast(0)
            require(count>AudioEngine.SR/4){"Take is too short."}
            val clean=r.vocal.copyOf(count); val a=AudioEngine.analyze(clean);a.root=f.root;a.minor=f.minor
            if(cancelRequested)throw CancellationException();val wet=AudioEngine.process(StudioDSP.tune(clean,a,.45),p.preset);if(cancelRequested)throw CancellationException()
            val mix=StudioDSP.mix(wet,b,.85,.65)
            fun write(name:String,data:FloatArray){val tmp=File(t.directory,name+".tmp");tmp.outputStream().buffered().use{AudioEngine.wav(it,data)};require(tmp.renameTo(File(t.directory,name))){"Could not save $name"}}
            write("isolated.wav",clean);write("vocal.wav",wet);write("mix.wav",mix)
            val pitch=a.notes.size;val range=if(pitch>0) "Pitch range: MIDI ${a.notes.minOf{it.midi}}–${a.notes.maxOf{it.midi}}." else "No stable pitch segments detected.";val report=String.format(Locale.US,"Calibration reduction %.1f dB; estimated delay %.1f ms; clipped %.2f%%; detected note segments %d. %s %s",r.erle,1000.0*r.delay/AudioEngine.SR,r.clipped*100,pitch,range,if(r.reliable)"Calibration filter passed; listen for residual leakage." else "Isolation not validated; raw recording retained.")
            File(t.directory,"report.txt").writeText(report);report
        }
        quality=result;mixFile=File(t.directory,"mix.wav");persist();status="Take rendered. Listen and compare before exporting."
    }
    fun guideText():String=plan?.let{ArtistEngine.guide(it.preset,key,bpm)}?:""
    private suspend fun persist(){val dir=project?:return;val current=plan;val o=JSONObject().put("filename",filename).put("bpm",bpm).put("key",key).put("direction",direction).put("take",takeDir?.name).put("quality",quality)
        if(current!=null){o.put("preset",JSONObject(StudioDSP.json(current.preset)));o.put("coach",current.coaching);o.put("notes",JSONArray(current.notes));o.put("lyrics",current.lyric)}
        withContext(Dispatchers.IO){val tmp=File(dir,"project.tmp");tmp.writeText(o.toString());require(tmp.renameTo(File(dir,"project.json"))){"Unable to save project"}}
        refresh()
    }
    fun open(dir:File){execute("Restoring project…"){
        val o=withContext(Dispatchers.IO){JSONObject(File(dir,"project.json").readText())};val original=dir.listFiles()?.firstOrNull{it.name.startsWith("original.")}?:error("Original audio missing")
        val data=withContext(Dispatchers.Default){val x=AudioIO.decode(context,Uri.fromFile(original));val a=AudioEngine.analyze(x,false);val f=MusicFeatures.analyze(x);a.root=f.root;a.minor=f.minor;Triple(x,a,f)}
        project=dir;beat=data.first;analysis=data.second;features=data.third;waveform=withContext(Dispatchers.Default){wave(data.first)};filename=o.getString("filename");duration=data.first.size.toDouble()/AudioEngine.SR;bpm=o.optDouble("bpm",120.0);key=o.optString("key");direction=o.optString("direction","Automatic")
        plan=o.optJSONObject("preset")?.let{val notes=o.optJSONArray("notes");ArtistPlan(StudioDSP.parse(it.toString()),o.optString("coach"),(0 until (notes?.length()?:0)).map{n->notes!!.getInt(n)},o.optString("lyrics"),true)}
        takeDir=o.optString("take").takeIf{it.matches(Regex("[a-f0-9-]{36}"))}?.let{File(dir,"takes/$it")};mixFile=takeDir?.let{File(it,"mix.wav").takeIf(File::isFile)};quality=o.optString("quality");advice="";page=if(plan==null)"Create" else "Project";status="Project restored."
    }}
    fun export(uri:Uri,zip:Boolean){val dir=project?:return;val text=guideText();val take=takeDir;execute("Exporting…"){withContext(Dispatchers.IO){val out=context.contentResolver.openOutputStream(uri,"w")?:error("Cannot open destination");out.use{if(!zip)it.write(text.toByteArray())else ZipOutputStream(it.buffered()).use{z->fun add(f:File){if(!f.isFile)return;z.putNextEntry(ZipEntry(f.name));f.inputStream().use{src->src.copyTo(z)};z.closeEntry()};z.putNextEntry(ZipEntry("BandLab-guide.txt"));z.write(text.toByteArray());z.closeEntry();dir.listFiles()?.filter{f->f.name.startsWith("original.")}?.forEach{f->add(f)};take?.listFiles()?.filter{f->f.isFile&&!f.name.endsWith(".tmp")}?.forEach{f->add(f)}}}};status="Export complete."}}
    override fun onCleared(){capture?.abort();LocalAI.cancel();stopPlayback();super.onCleared()}
}
