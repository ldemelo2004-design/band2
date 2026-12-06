package br.band2.studio;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.ByteArrayOutputStream;
public class AudioEngineTest {
    @Test public void pitchAndRender() throws Exception {
        float[] x=new float[AudioEngine.SR*2];
        for(int i=0;i<x.length;i++)x[i]=(float)(.2*Math.sin(2*Math.PI*440*i/AudioEngine.SR));
        assertEquals(440,AudioEngine.pitch(x,0,2048),3);
        AudioEngine.Analysis a=AudioEngine.analyze(x);
        assertFalse(a.notes.isEmpty());assertEquals(69,a.notes.get(0).midi);
        float[] beat=AudioEngine.beat(x,a,"Emo Trap",0,120);
        float[] wet=AudioEngine.process(x,AudioEngine.preset(a,"Emo Trap",0));
        float[] mix=AudioEngine.mix(wet,beat);
        assertEquals(x.length,mix.length);
        double energy=0;for(float v:beat){assertTrue(Float.isFinite(v));energy+=v*v;}
        assertTrue(energy>0);
        for(float v:mix)assertTrue(Math.abs(v)<=.951);
        ByteArrayOutputStream o=new ByteArrayOutputStream();AudioEngine.wav(o,mix);assertEquals(44+2*x.length,o.size());
        assertEquals('R',o.toByteArray()[0]);
    }
    @Test public void silenceRejected(){try{AudioEngine.analyze(new float[AudioEngine.SR]);fail();}catch(IllegalArgumentException expected){}}
}
