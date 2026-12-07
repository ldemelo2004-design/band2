package br.band2.studio
import org.json.JSONObject
import java.util.Locale
internal data class ArtistPlan(val preset: AudioEngine.Preset, val coaching: String, val notes: List<Int>, val lyric: String, val ai: Boolean)
internal object ArtistEngine {
    val directions = listOf("Automatic", "Clean", "Melodic", "Emotional", "Rap", "Aggressive", "Atmospheric")
    // Candidate design is deterministic, measured and reproducible. The actual local model
    // selects among six documented treatments instead of regenerating every numeric field.
    val treatments = listOf("Balanced", "Clear & dry", "Intimate melodic", "Atmospheric", "Rhythmic punch", "Warm & smooth")
    fun defaultChoice(direction:String,a:AudioEngine.Analysis,f:MusicFeatures.Result):Int = when(direction){
        "Clean"->1; "Melodic","Emotional"->2; "Atmospheric"->3; "Rap","Aggressive"->4; "Natural"->5
        else -> if(f.midRatio>.65)1 else if(f.lowRatio>.65)4 else if(a.bpm in 60.0..100.0)5 else 0
    }
    fun measuredPlan(a:AudioEngine.Analysis,f:MusicFeatures.Result,bpm:Double,choice:Int,aiSelected:Boolean=false):ArtistPlan {
        require(choice in treatments.indices){"Unknown treatment"}
        val low=f.lowRatio.coerceIn(0.0,1.0);val mid=f.midRatio.coerceIn(0.0,1.0);val high=f.highRatio.coerceIn(0.0,1.0)
        val ratio=doubleArrayOf(2.6,2.8,2.2,2.1,3.7,2.4)[choice]
        val wet=doubleArrayOf(.09,.035,.16,.29,.055,.10)[choice]*(1-.5*mid)
        val echo=doubleArrayOf(.06,.025,.10,.18,.05,.035)[choice]*(1-.35*mid)
        val drive=doubleArrayOf(1.08,1.0,1.03,1.02,1.24,1.15)[choice]*(1-.08*high)
        val hp=(65+95*low+if(choice==1)15 else 0).coerceIn(55.0,180.0)
        val delay=60000.0/bpm.coerceIn(60.0,200.0)*if(choice==3).75 else .5
        val preset=StudioDSP.valid(treatments[choice]+" Vocal",doubleArrayOf(hp,-18.0,ratio,drive,echo,wet,delay))
        val root=60+Math.floorMod(f.root,12);val third=if(f.minor)3 else 4
        val motif=when(choice){1->listOf(0,2,0,0);2->listOf(0,third,7,third);3->listOf(7,third,2,0);4->listOf(0,0,2,0);5->listOf(0,third,2,0);else->listOf(0,2,third,0)}
        val notes=motif.map{root+it}.map{if(it>76)it-12 else it}
        val guidance=when(choice){1->"Start with a short, clearly articulated phrase. Keep the delivery dry and listen for consonants.";2->"Hum the four-note motif, then sing it with your words. Keep the first note comfortable and breathe after the phrase.";3->"Use a relaxed sustained phrase. Leave a beat of space before repeating, so the ambience does not obscure the next line.";4->"Tap the beat, then speak a short line in rhythm before singing or rapping. Leave a pause between phrases.";5->"Try a gentle, low-effort phrase. Keep your volume steady and avoid forcing high notes.";else->"Listen to the beat, count four pulses, and practice the short guide phrase before recording."}
        return ArtistPlan(preset,guidance,notes,"",aiSelected)
    }
    fun choice(text:String):Int {
        val value=text.trim()
        require(value.length==1 && value[0] in '0'..'5'){"AI did not choose a valid treatment"}
        return value.toInt()
    }
    fun select(context:android.content.Context,a:AudioEngine.Analysis,f:MusicFeatures.Result,bpm:Double,direction:String,request:String,stream:LocalAI.Stream?=null):ArtistPlan{
        val system="Select one vocal treatment for the measured beat and requested style. Output ONLY one digit: 0 balanced; 1 clear dry; 2 intimate melodic; 3 atmospheric; 4 rhythmic punch; 5 warm smooth."
        val evidence=String.format(Locale.US,"BPM %.0f; bass %.0f%% mid %.0f%% highs %.0f%%; crest %.1f; key %s; direction %s; request %s",bpm,f.lowRatio*100,f.midRatio*100,f.highRatio*100,a.peak/a.rms.coerceAtLeast(.00001),f.key(),direction,request.take(200))
        val answer=LocalAI.choose(context,system,evidence,stream)
        return measuredPlan(a,f,bpm,choice(answer),true)
    }
    fun plan(text: String, root: Int, minor: Boolean, bpm: Double): ArtistPlan {
        val start = text.indexOf('{'); val end = text.lastIndexOf('}')
        require(start >= 0 && end > start) { "The model did not return a complete plan. Retry." }
        val o = JSONObject(text.substring(start, end + 1))
        val native = o.getJSONObject("preset")
        val keys = listOf("highPass","threshold","ratio","drive","delayMix","reverbMix","delayMs")
        val bounds = listOf(40.0..250.0,-40.0..-5.0,1.0..12.0,0.5..2.5,0.0..0.45,0.0..0.45,30.0..1000.0)
        val values = keys.mapIndexed { i,k -> native.getDouble(k).also { require(it.isFinite() && it in bounds[i]) { "Invalid model parameter: $k" } } }.toDoubleArray()
        val name = o.optString("name","Artist Vocal").take(60).ifBlank { "Artist Vocal" }
        val guide = o.getString("coach").take(900)
        val scale = if(minor) listOf(0,2,3,5,7,8,10) else listOf(0,2,4,5,7,9,11)
        val raw = o.optJSONArray("notes")
        val notes = (0 until (raw?.length() ?: 0).coerceAtMost(8)).mapNotNull { i -> raw?.optInt(i,-1)?.takeIf { it in 48..76 && Math.floorMod(it-root,12) in scale } }
        require(notes.size >= 3) { "The melody was outside the selected key. Retry." }
        return ArtistPlan(StudioDSP.valid(name,values),guide,notes,o.optString("lyrics").take(500),true)
    }
    fun guide(p: AudioEngine.Preset, key: String, bpm: Double): String {
        fun n(v:Double)=String.format(Locale.US,"%.1f",v)
        val low=(-((p.highPass-50)/25)).coerceIn(-6.0,0.0)
        return """
${p.name} — BandLab reconstruction
Tempo: ${n(bpm)} BPM | Candidate key: $key
AutoPitch (separate): select the candidate key and a natural/classic mode if available. Adjust by ear.
1. Graphic EQ — 100 Hz ${n(low)} dB; 200 Hz -1 dB; 400 Hz -1 dB; 800 Hz 0 dB; 1.6k +1 dB; 3.2k +1 dB; 6.4k 0 dB; Level 0 dB.
2. FBK Compressor — target ratio ${n(p.ratio)}:1 and threshold ${n(p.threshold)} dB as starting targets; confirm controls in your installed BandLab. Adjust threshold on your actual voice.
3. Studio Reverb — Mix ${(p.reverbMix*100).toInt()}%; Size 24%; Tone 24%.
Optional rhythmic echo: target ${p.delayMs.toInt()} ms with ${(p.delayMix*100).toInt()}% wet, only if a compatible delay is available.
Native processing is an approximation, not a proprietary BandLab preset. Effect names and the Graphic EQ/Reverb controls are documented; exact ranges, Free entitlement and compressor mapping have not been verified on Android. BandLab access may require Membership in some regions.
Open Studio > vocal track > FX > Create Preset > add effects in order > Save As. No direct import.
Sources: bandlab.com/fx ; help.bandlab.com/hc/en-us/articles/900000100726-Creating-Custom-FX-Presets
""".trimIndent()
    }
    fun melody(notes:List<Int>, bpm:Double): FloatArray {
        val sr=AudioEngine.SR; val length=(sr*60.0/bpm.coerceIn(60.0,200.0)).toInt()
        return FloatArray(length*notes.size){ i -> val phase=i%length;val t=phase.toDouble()/sr; val f=440.0*Math.pow(2.0,(notes[i/length]-69)/12.0); val env=minOf(1.0,phase/400.0,(length-phase)/600.0); (0.25*env*kotlin.math.sin(2*Math.PI*f*t)).toFloat() }
    }
}
