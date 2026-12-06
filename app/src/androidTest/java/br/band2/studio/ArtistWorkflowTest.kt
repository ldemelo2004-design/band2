package br.band2.studio

import org.junit.Test
import org.junit.Assert.*
import androidx.test.platform.app.InstrumentationRegistry

class ArtistWorkflowTest {
 @Test fun parsesRealModelPlan(){
   val c=InstrumentationRegistry.getInstrumentation().targetContext
   val result=LocalAI.inference(c,"Return only JSON: {name:string,preset:{highPass:number,threshold:number,ratio:number,drive:number,delayMix:number,reverbMix:number,delayMs:number},coach:string,notes:[MIDI integers],lyrics:string}. Native parameters highPass 40..250, threshold -40..-5, ratio 1..12, drive 0.5..2.5, delayMix and reverbMix 0..0.45, delayMs 30..1000. Give 3-8 notes of C major between 48 and 76 and practical coaching.","Beat 120 BPM C major, bass-heavy, dense midrange, melodic vocal. Produce the full plan.",512)
   val p=ArtistEngine.plan(result,0,false,120.0)
   assertTrue(p.notes.size>=3)
   assertTrue(p.coaching.isNotBlank())
   assertTrue(ArtistEngine.guide(p.preset,"C Major",120.0).contains("Graphic EQ"))
   assertTrue(ArtistEngine.melody(p.notes,120.0).any{kotlin.math.abs(it)>.05})
 }
 @Test fun rejectsOutOfRange(){
   val invalid="""{"name":"Invalid","preset":{"highPass":10000,"threshold":-18,"ratio":3,"drive":1,"delayMix":0.1,"reverbMix":0.1,"delayMs":250},"coach":"Test","notes":[60,62,64]}"""
   try{ArtistEngine.plan(invalid,0,false,120.0);fail("Invalid preset accepted")}catch(_:IllegalArgumentException){}
 }
}
