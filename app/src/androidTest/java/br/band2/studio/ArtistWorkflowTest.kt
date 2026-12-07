package br.band2.studio
import org.junit.Test
import org.junit.Assert.*
import androidx.test.platform.app.InstrumentationRegistry
import android.os.SystemClock
import kotlin.math.*
class ArtistWorkflowTest {
 private fun signal(freq:Double):FloatArray=FloatArray(AudioEngine.SR*4){i->
   val t=i.toDouble()/AudioEngine.SR
   val env=if((i%(AudioEngine.SR/2))<AudioEngine.SR/10)1.0 else .2
   (.4*sin(2*PI*freq*t)*env).toFloat()
 }
 @Test fun parsesRealModelPlan(){
   val c=InstrumentationRegistry.getInstrumentation().targetContext
   val bass=signal(100.0);val bright=signal(3300.0)
   val a=AudioEngine.analyze(bass,false);val f=MusicFeatures.analyze(bass)
   val b=AudioEngine.analyze(bright,false);val g=MusicFeatures.analyze(bright)
   val before=SystemClock.elapsedRealtime()
   val p=ArtistEngine.select(c,a,f,120.0,"Melodic","Intimate clear vocal")
   val elapsed=SystemClock.elapsedRealtime()-before
   assertTrue("Actual model selection required",p.ai)
   assertTrue("AI selection exceeded 90 seconds: $elapsed",elapsed<90000)
   assertTrue(p.notes.size>=3)
   assertTrue(p.coaching.isNotBlank())
   assertTrue(ArtistEngine.guide(p.preset,"C Major",120.0).contains("Graphic EQ"))
   assertTrue(ArtistEngine.melody(p.notes,120.0).any{abs(it)>.05})
   val start=SystemClock.elapsedRealtime()
   val q=ArtistEngine.select(c,b,g,140.0,"Rap","Dry punchy delivery")
   val warm=SystemClock.elapsedRealtime()-start
   assertTrue("Warm selection exceeded 40 seconds: $warm",warm<40000)
   assertTrue(q.ai)
   assertNotEquals("Different input should produce different measured treatment values",p.preset.highPass,q.preset.highPass,.01)
   val vocal=signal(220.0);val out=AudioEngine.process(vocal,p.preset)
   assertEquals(vocal.size,out.size);assertTrue(out.all{it.isFinite()});assertTrue(out.any{abs(it)>.01})
   android.util.Log.i("BAND2-benchmark","Model="+LocalAI.modelId(c)+" coldMs="+elapsed+" warmMs="+warm+" "+LocalAI.lastTiming)
 }
 @Test fun rejectsOutOfRange(){
   for(s in listOf("6","-1","1 2","invalid","")){try{ArtistEngine.choice(s);fail("Invalid selection accepted")}catch(_:IllegalArgumentException){}}
 }
 @Test fun measuredPlanWorksWithoutModel(){
   val x=signal(150.0);val a=AudioEngine.analyze(x,false);val f=MusicFeatures.analyze(x)
   val p=ArtistEngine.measuredPlan(a,f,120.0,2)
   assertFalse(p.ai);assertTrue(p.notes.size>=3);assertTrue(p.preset.reverbMix>0)
 }
}
