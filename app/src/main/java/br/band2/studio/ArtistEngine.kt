package br.band2.studio
import org.json.JSONObject
import java.util.Locale
internal data class ArtistPlan(val preset: AudioEngine.Preset, val coaching: String, val notes: List<Int>, val lyric: String, val ai: Boolean)
internal object ArtistEngine {
    val directions = listOf("Automatic", "Clean", "Melodic", "Emotional", "Rap", "Aggressive", "Atmospheric")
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
