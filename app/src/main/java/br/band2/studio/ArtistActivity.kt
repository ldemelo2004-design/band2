package br.band2.studio

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.util.Locale

private val Background=Color(0xFF111216)
private val Panel=Color(0xFF1D1F26)
private val Raised=Color(0xFF292B35)
private val Ink=Color(0xFFEFEFF5)
private val Muted=Color(0xFFA6A7B3)
private val Accent=Color(0xFFD2C9FF)
private val Scheme=darkColorScheme(primary=Accent,onPrimary=Color(0xFF242036),background=Background,surface=Panel,onSurface=Ink,onBackground=Ink,secondary=Muted,surfaceVariant=Raised,onSurfaceVariant=Muted)

class ArtistActivity:ComponentActivity(){
    private val artist:ArtistViewModel by viewModels()
    override fun onStop(){artist.onBackground();super.onStop()}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.statusBarColor=android.graphics.Color.parseColor("#111216")
        window.navigationBarColor=android.graphics.Color.parseColor("#111216")
        setContent{MaterialTheme(colorScheme=Scheme){ArtistScreen(artist)}}
    }
}
@Composable private fun ArtistScreen(vm:ArtistViewModel){
    val context=LocalContext.current
    val clipboard=LocalClipboardManager.current
    var settings by remember{mutableStateOf(false)}
    val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let(vm::importBeat)}
    val mic=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){if(it)vm.startTake()else vm.status="Microphone permission is required."}
    val txt=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")){it?.let{u->vm.export(u,false)}}
    val diag=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")){u->u?.let{uri->vm.exportDiagnostic(uri)}}
    val zip=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")){it?.let{u->vm.export(u,true)}}
    val canRecord={if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)vm.startTake()else mic.launch(Manifest.permission.RECORD_AUDIO)}
    if(settings)AlertDialog(onDismissRequest={settings=false},title={Text("Artist intelligence")},text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){Text("Embedded model: "+LocalAI.modelId(context));Text("On-device inference. No cloud upload.");Text(LocalAI.lastTiming);Text("Headphone-free recovery is experimental. Current final audio chain is mono 22.05 kHz; original beat file is retained.")}},confirmButton={TextButton(onClick={settings=false}){Text("Done")}},dismissButton={TextButton(enabled=!vm.busy&&!vm.aiBusy,onClick={settings=false;diag.launch("BAND2-diagnostic.txt")}){Text("Export diagnostic")}})
    Scaffold(containerColor=Background,topBar={
        Row(Modifier.fillMaxWidth().padding(horizontal=22.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
            Text("BAND2",fontSize=27.sp,fontWeight=FontWeight.Black,letterSpacing=(-1).sp,color=Ink)
            Text(".",fontSize=27.sp,fontWeight=FontWeight.Black,color=Accent)
            Spacer(Modifier.weight(1f))
            IconButton(onClick={settings=true}){Icon(Icons.Outlined.Settings,"Settings",tint=Muted)}
        }
    },bottomBar={
        NavigationBar(containerColor=Panel){listOf("Create" to Icons.Outlined.AddCircleOutline,"Project" to Icons.Outlined.GraphicEq,"Library" to Icons.Outlined.FolderOpen).forEach{(name,icon)->
            NavigationBarItem(selected=vm.page==name,onClick={if(!vm.recording)vm.page=name},icon={Icon(icon,null)},label={Text(name)},colors=NavigationBarItemDefaults.colors(indicatorColor=Raised,selectedIconColor=Accent,selectedTextColor=Accent))
        }}
    }){padding->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal=20.dp)){
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)){
                when(vm.page){
                    "Create"->{
                        Header("ARTIST INTELLIGENCE","Find your sound.","A personal vocal producer for your beat.")
                        Section{
                            Row(verticalAlignment=Alignment.CenterVertically){Icon(Icons.Outlined.GraphicEq,null,tint=Accent,modifier=Modifier.size(32.dp));Spacer(Modifier.width(12.dp));Column(Modifier.weight(1f)){Text(if(vm.filename.isEmpty())"Import instrumental" else vm.filename,fontWeight=FontWeight.SemiBold);Small(if(vm.filename.isEmpty())"MP3, WAV, FLAC, M4A" else formatTime(vm.duration))}}
                            if(vm.waveform.isNotEmpty()){Wave(vm.waveform);Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedButton(onClick={if(vm.playing)vm.stopPlayback()else vm.playBeat()},enabled=!vm.busy){Icon(if(vm.playing)Icons.Outlined.Stop else Icons.Outlined.PlayArrow,null);Text(if(vm.playing)"Stop"else"Listen")};TextButton(onClick={pick.launch(arrayOf("audio/*"))},enabled=!vm.busy&&!vm.aiBusy){Text("Replace")}}}
                            else Primary("Import beat",!vm.busy&&!vm.aiBusy){pick.launch(arrayOf("audio/*"))}
                        }
                        if(vm.filename.isNotEmpty()){
                            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){Metric("TEMPO",vm.bpm.toInt().toString()+" BPM",Modifier.weight(1f));Metric("KEY",vm.key,Modifier.weight(1f))}
                            Section{Text("Vocal direction",fontWeight=FontWeight.SemiBold);Direction(vm);OutlinedTextField(value=vm.request,onValueChange={vm.request=it.take(500)},label={Text("Creative direction (optional)")},modifier=Modifier.fillMaxWidth(),maxLines=3,enabled=!vm.busy&&!vm.aiBusy)}
                            Primary("Create vocal preset",!vm.busy&&!vm.aiBusy){vm.generate()}
                        }
                        Small("Private · Local AI · Original beat retained")
                    }
                    "Project"->{
                        Header("YOUR ACTIVE PROJECT",if(vm.filename.isEmpty())"No project yet" else "Make it yours.","Create, practice and record with your personal producer.")
                        val p=vm.plan
                        if(p==null){Section{Small("Import a beat and generate your first vocal plan.");Primary("Go to Create",!vm.busy&&!vm.aiBusy){vm.page="Create"}}}
                        else {
                            Section{Small(if(p.ai)"AI-SELECTED PLAN" else "MEASURED STARTING PLAN");Text(p.coaching,fontSize=16.sp,lineHeight=23.sp);if(p.lyric.isNotBlank()){HorizontalDivider(color=Raised);Small("ORIGINAL LYRIC IDEA");Text(p.lyric)}
                                Small("MELODY GUIDE · ONE NOTE PER BEAT");Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){p.notes.forEach{note->Box(Modifier.weight(1f).height(44.dp).background(Raised,RoundedCornerShape(8.dp)),contentAlignment=Alignment.Center){Text(noteName(note),fontSize=12.sp,color=Accent)}}}
                                OutlinedButton(onClick=vm::playGuide,enabled=!vm.busy&&!vm.aiBusy){Icon(Icons.Outlined.PlayArrow,null);Text("Listen to melody")}
                            }
                            Section{Small(if(p.ai)"VOCAL PRESET · AI SELECTED" else "VOCAL PRESET · DSP DRAFT");Text(p.preset.name,fontSize=22.sp,fontWeight=FontWeight.SemiBold);Text("BandLab reconstruction",color=Accent,fontWeight=FontWeight.Medium);Text("Native treatment · Reconstruct in BandLab",fontSize=13.sp,color=Muted);PresetDetails(p.preset);var guideOpen by remember{mutableStateOf(false)};TextButton(onClick={guideOpen=!guideOpen}){Text(if(guideOpen)"Hide BandLab guide" else "Show BandLab guide")};if(guideOpen)Text(vm.guideText(),fontSize=13.sp,lineHeight=19.sp,color=Muted)
                                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedButton(onClick={clipboard.setText(AnnotatedString(vm.guideText()));vm.status="Preset copied."}){Text("Copy")};OutlinedButton(onClick={txt.launch("BAND2-preset.txt")},enabled=!vm.busy&&!vm.aiBusy){Text("Export guide")}}
                                TextButton(onClick={val intent=context.packageManager.getLaunchIntentForPackage("com.bandlab.bandlab");if(intent!=null)context.startActivity(intent)else vm.status="BandLab is not installed or not visible."}){Text("Open BandLab")}
                            }
                            Section{Small("ZERO BLEED");Text("Record without headphones",fontSize=20.sp,fontWeight=FontWeight.SemiBold);Small("Keep the phone still. Stay silent during calibration, then sing with the speaker beat. The microphone is not routed back to the speaker.")
                                Wave(vm.waveform);Text(formatTime(vm.seconds),fontSize=32.sp,fontWeight=FontWeight.Light)
                                LinearProgressIndicator(progress={vm.peak.coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth(),color=if(vm.peak>.98f)Color(0xFFFF8989)else Accent,trackColor=Raised)
                                Small("Monitor volume · "+(vm.monitor*100).toInt()+"%");Slider(value=vm.monitor,onValueChange={vm.monitor=it},valueRange=.1f..1f,enabled=!vm.busy&&!vm.aiBusy)
                                Primary(if(vm.recording)"Stop recording"else"Calibrate & record",vm.recording||!vm.busy&&!vm.aiBusy){if(vm.recording)vm.cancel()else canRecord()}
                                vm.takeDir?.let{take->HorizontalDivider(color=Raised);Small("Recovery strength · "+(vm.isolation*100).toInt()+"%");Slider(value=vm.isolation,onValueChange={vm.isolation=it},enabled=!vm.busy&&!vm.aiBusy);OutlinedButton(onClick=vm::recoverAgain,enabled=!vm.busy&&!vm.aiBusy){Text("Recover / apply current preset")};if(vm.quality.isNotBlank())Text(vm.quality,color=Muted,fontSize=13.sp)
                                    listOf("Raw microphone" to "microfone-original.wav","Isolated vocal" to "isolated.wav","Preset vocal" to "vocal.wav","Final mix" to "mix.wav").forEach{(label,name)->val f=File(take,name);if(f.isFile)TextButton(onClick={vm.play(f)},enabled=!vm.busy){Icon(Icons.Outlined.PlayArrow,null);Text(label)}}
                                    if(vm.mixFile!=null){if(!vm.renderCurrent)Small("Existing audio uses a previous preset. Recover / apply the current preset before export.");Primary("Export production package",!vm.busy&&!vm.aiBusy&&vm.renderCurrent){zip.launch("BAND2-production.zip")}}
                                }
                            }
                            Section{Small("PRODUCER GUIDANCE");OutlinedTextField(value=vm.request,onValueChange={vm.request=it.take(500)},label={Text("Ask about this song")},modifier=Modifier.fillMaxWidth(),maxLines=4,enabled=!vm.busy&&!vm.aiBusy);Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedButton(onClick=vm::ask,enabled=!vm.busy&&!vm.aiBusy&&vm.request.isNotBlank()){Text("Get advice")};OutlinedButton(onClick=vm::refineAI,enabled=!vm.busy&&!vm.aiBusy){Text("AI refinement")}};if(vm.advice.isNotBlank())Text(vm.advice,lineHeight=22.sp);if(vm.aiStatus.isNotBlank())Small(vm.aiStatus);if(vm.previousPlan!=null)TextButton(onClick=vm::undoPreset,enabled=!vm.busy&&!vm.aiBusy){Text("Restore previous preset")}}
                        }
                    }
                    else->{
                        Header("LOCAL COLLECTION","Your music.","Saved projects and vocal plans.")
                        if(vm.projects.isEmpty())Section{Small("No saved projects yet. Import a beat to start.")}
                        vm.projects.forEach{dir->
                            val name=remember(dir){runCatching{org.json.JSONObject(File(dir,"project.json").readText()).optString("filename","Project")}.getOrDefault("Project")}
                            Section{Row(verticalAlignment=Alignment.CenterVertically){Icon(Icons.Outlined.FolderOpen,null,tint=Accent);Spacer(Modifier.width(12.dp));Text(name,Modifier.weight(1f),fontWeight=FontWeight.Medium);TextButton(onClick={vm.open(dir)},enabled=!vm.busy&&!vm.aiBusy){Text("Open")}}}
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            Surface(color=Panel,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth().padding(bottom=8.dp)){
                Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                    if(vm.busy||vm.aiBusy)LinearProgressIndicator(modifier=Modifier.fillMaxWidth(),color=Accent,trackColor=Raised)
                    Row(verticalAlignment=Alignment.CenterVertically){Text(if(vm.aiBusy)vm.aiStatus else vm.status,color=Muted,fontSize=12.sp,modifier=Modifier.weight(1f));if(vm.busy||vm.aiBusy)TextButton(onClick=vm::cancel){Text(if(vm.recording)"Stop"else"Cancel")}}
                    if(vm.playing)TextButton(onClick=vm::stopPlayback){Text("Stop playback")}
                }
            }
        }
    }
}
@Composable private fun Header(k:String,title:String,body:String){Column(verticalArrangement=Arrangement.spacedBy(5.dp)){Text(k,color=Accent,fontSize=11.sp,letterSpacing=2.sp,fontWeight=FontWeight.Medium);Text(title,fontSize=32.sp,letterSpacing=(-1).sp,fontWeight=FontWeight.SemiBold);Text(body,color=Muted,fontSize=14.sp)}}
@Composable private fun Small(text:String){Text(text,color=Muted,fontSize=12.sp,lineHeight=17.sp)}
@Composable private fun Section(content:@Composable ColumnScope.()->Unit){Surface(color=Panel,shape=RoundedCornerShape(20.dp),modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)}}
@Composable private fun Primary(text:String,enabled:Boolean,onClick:()->Unit){Button(onClick=onClick,enabled=enabled,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp),shape=RoundedCornerShape(13.dp)){Text(text,fontWeight=FontWeight.SemiBold)}}
@Composable private fun Metric(label:String,value:String,modifier:Modifier){Surface(modifier=modifier,shape=RoundedCornerShape(15.dp),color=Panel){Column(Modifier.padding(12.dp)){Small(label);Text(value,fontSize=17.sp,fontWeight=FontWeight.SemiBold)}}}
@Composable private fun Direction(vm:ArtistViewModel){var open by remember{mutableStateOf(false)};Box{OutlinedButton(onClick={open=true},enabled=!vm.busy&&!vm.aiBusy,modifier=Modifier.fillMaxWidth()){Text(vm.direction,Modifier.weight(1f));Icon(Icons.Outlined.KeyboardArrowDown,null)};DropdownMenu(expanded=open,onDismissRequest={open=false}){ArtistEngine.directions.forEach{DropdownMenuItem(text={Text(it)},onClick={vm.direction=it;open=false})}}}}
@Composable private fun Wave(data:List<Float>){Canvas(Modifier.fillMaxWidth().height(66.dp)){if(data.isNotEmpty()){val w=size.width/data.size;data.forEachIndexed{i,a->val h=(a.coerceIn(.02f,1f)*size.height/2);drawLine(Accent.copy(alpha=.8f),Offset((i+.5f)*w,size.height/2-h),Offset((i+.5f)*w,size.height/2+h),strokeWidth=(w*.5f).coerceAtLeast(1f),cap=StrokeCap.Round)}}}}
private fun formatTime(s:Double)=String.format(Locale.US,"%02d:%02d",s.toInt()/60,s.toInt()%60)
@Composable private fun PresetDetails(p:AudioEngine.Preset){
    val labels=listOf("01 · High-pass" to String.format(Locale.US,"%.0f Hz",p.highPass),"02 · Compressor" to String.format(Locale.US,"%.1f:1 / %.0f dB",p.ratio,p.threshold),"03 · Color / saturation" to String.format(Locale.US,"%.2f×",p.drive),"04 · Tempo delay" to String.format(Locale.US,"%.0f ms · %.0f%%",p.delayMs,p.delayMix*100),"05 · Space / reverb" to String.format(Locale.US,"%.0f%%",p.reverbMix*100))
    labels.forEach{(name,value)->Row(Modifier.fillMaxWidth().background(Raised,RoundedCornerShape(10.dp)).padding(12.dp),verticalAlignment=Alignment.CenterVertically){Text(name,Modifier.weight(1f),fontSize=12.sp,color=Muted);Text(value,fontSize=14.sp,color=Ink)}}
    Small("Threshold is provisional until your voice is recorded. These are BAND2 native values, not verified proprietary BandLab parameters.")
}
private fun noteName(n:Int)=listOf("C","C#","D","D#","E","F","F#","G","G#","A","A#","B")[Math.floorMod(n,12)]+(n/12-1)
