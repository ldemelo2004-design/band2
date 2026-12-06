package br.band2.studio;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.ByteArrayOutputStream;
public class StudioDSPTest {
    @Test public void spectralAndMidi()throws Exception{
        float[] x=new float[AudioEngine.SR*2];for(int i=0;i<x.length;i++)x[i]=(float)(.25*Math.sin(2*Math.PI*440*i/AudioEngine.SR));
        MusicFeatures.Result r=MusicFeatures.analyze(x);assertEquals(440,r.centroid,25);assertTrue(r.midRatio>.95);
        AudioEngine.Analysis a=AudioEngine.analyze(x);ByteArrayOutputStream o=new ByteArrayOutputStream();StudioDSP.midi(o,a,120);assertEquals(77,o.toByteArray()[0]);assertTrue(o.size()>24);
        float[] tuned=StudioDSP.tune(x,a,.7);assertEquals(x.length,tuned.length);for(float v:tuned)assertTrue(Float.isFinite(v));
        float[] master=StudioDSP.master(x);for(float v:master)assertTrue(Math.abs(v)<=.951);
    }
    @Test public void boundParameters(){AudioEngine.Preset p=StudioDSP.valid("x",new double[]{0,-100,99,2,3,4,0});assertEquals(40,p.highPass,0);assertEquals(.45,p.delayMix,0);assertEquals(12,p.ratio,0);}
}
