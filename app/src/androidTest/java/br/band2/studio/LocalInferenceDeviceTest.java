package br.band2.studio;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
@RunWith(AndroidJUnit4.class)
public class LocalInferenceDeviceTest {
 @Test public void bundledModelStreamsAndAnswersTwice() throws Exception {
  Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
  assertTrue(LocalAI.diagnostics(c),LocalAI.available(c));
  assertNotEquals("não incluído",LocalAI.modelId(c));
  java.util.concurrent.atomic.AtomicInteger callbacks=new java.util.concurrent.atomic.AtomicInteger();
  String a=LocalAI.inference(c,"Responda em português em uma frase.","O que faz um compressor de áudio?",64,new LocalAI.Stream(){public void update(String s){if(!s.isEmpty())callbacks.incrementAndGet();}});
  assertNotNull(a);assertTrue(a.trim().length()>8);assertTrue("No real stream",callbacks.get()>0);
  String b=LocalAI.inference(c,"Responda em português em uma frase.","Para que serve um delay musical?",64);
  assertTrue(b.trim().length()>8);assertFalse(b.contains("EMPTY_RESPONSE"));
  android.util.Log.i("BAND2-test",LocalAI.lastTiming);
  AudioEngine.Preset p=StudioDSP.valid("Vocal teste",new double[]{85,-18,3,1.1,.2,.12,300});assertEquals(p.name,StudioDSP.parse(StudioDSP.json(p)).name);
  assertEquals("ação",LocalAI.visible("açãoACTION: {test}".getBytes(java.nio.charset.StandardCharsets.UTF_8),false));
 }
}
