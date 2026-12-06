package br.band2.studio;
import org.junit.Test;
import static org.junit.Assert.*;
public class PresetLabTest {
 @Test public void candidatesDependOnSpectrum(){
  AudioEngine.Analysis a=new AudioEngine.Analysis();a.bpm=140;
  MusicFeatures.Result bass=new MusicFeatures.Result(),mid=new MusicFeatures.Result();
  bass.lowRatio=.8;bass.midRatio=.15;mid.lowRatio=.1;mid.midRatio=.8;
  java.util.List<AudioEngine.Preset> x=PresetLab.create(a,bass,"Funk",140,10),y=PresetLab.create(a,mid,"Funk",140,10);
  assertEquals(10,x.size());assertTrue(x.get(0).highPass>y.get(0).highPass);
  assertNotEquals(x.get(0).name,x.get(1).name);assertEquals(-18,x.get(0).threshold,0);
 }
}
