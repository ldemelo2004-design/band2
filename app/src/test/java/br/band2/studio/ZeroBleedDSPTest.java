package br.band2.studio;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Random;
public class ZeroBleedDSPTest {
 @Test public void recoversVoiceWithoutTrainingOnVoice(){
  int sr=ZeroBleedDSP.SR,n=sr*2,delay=1937;
  float[] ref=new float[ZeroBleedDSP.START+n],mic=new float[ref.length+delay+sr/4],voice=new float[n];
  Random r=new Random(42);
  for(int i=0;i<ref.length;i++)if(i<ZeroBleedDSP.CAL||i>=ZeroBleedDSP.START)ref[i]=(r.nextFloat()-.5f)*.6f;
  for(int i=0;i<ref.length;i++){mic[i+delay]+=.48f*ref[i];if(i+delay+83<mic.length)mic[i+delay+83]+=.16f*ref[i];}
  for(int i=0;i<n;i++){voice[i]=(float)(.13*Math.sin(2*Math.PI*220*i/sr)+.04*Math.sin(2*Math.PI*440*i/sr));mic[ZeroBleedDSP.START+delay+i]+=voice[i];}
  ZeroBleedDSP.Result out=ZeroBleedDSP.recover(ref,mic,n,1);assertTrue(out.reliable);assertTrue(out.erle>8);assertTrue(Math.abs(out.delay-delay)<=8);
  // Recovery is aligned at the FIR origin; compare the corresponding vocal offset.
  int shift=out.delay-delay;double err=0,raw=0,power=0;
  for(int i=1000;i<n-1000;i++){double target=voice[i+shift],v=out.vocal[i]-target,u=mic[ZeroBleedDSP.START+out.delay+i]-target;err+=v*v;raw+=u*u;power+=target*target;}
  assertTrue("Residual must improve",err<raw*.65);assertTrue(power>0);
 }
 @Test public void zeroStrengthDoesNotSubtract(){
  int sr=ZeroBleedDSP.SR,n=sr,delay=1000;float[] ref=new float[ZeroBleedDSP.START+n],mic=new float[ref.length+delay+sr];Random rng=new Random(1);
  for(int i=0;i<ref.length;i++){ref[i]=(rng.nextFloat()-.5f)*.4f;mic[i+delay]=ref[i]*.5f;}
  ZeroBleedDSP.Result out=ZeroBleedDSP.recover(ref,mic,n,0);for(int i=0;i<n;i++)assertEquals(mic[ZeroBleedDSP.START+out.delay+i],out.vocal[i],1e-6);
 }
 @Test public void optimizedRangeMatchesDirectFilter(){
  Random rng=new Random(7);float[] ref=new float[23000];for(int i=0;i<ref.length;i++)ref[i]=(rng.nextFloat()-.5f);
  int[] taps={0,17,48,255,767};double[] coeff={.4,-.1,.07,.2,-.03};
  for(int start:new int[]{-30,0,500,22000}){
   float[] result=ZeroBleedDSP.predictRange(ref,start,20000,taps,coeff,()->false);
   for(int i=0;i<result.length;i++)assertEquals("sample "+(start+i),ZeroBleedDSP.predict(ref,start+i,taps,coeff),result[i],1e-5);
  }
 }
 @Test public void recoveryCanCancel(){
  float[] x=new float[ZeroBleedDSP.START+ZeroBleedDSP.SR];
  try{ZeroBleedDSP.recover(x,x,ZeroBleedDSP.SR,1,()->true);fail("Expected cancellation");}catch(java.util.concurrent.CancellationException expected){}
 }
}
