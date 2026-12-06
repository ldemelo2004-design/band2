package br.band2.studio;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
@RunWith(AndroidJUnit4.class)
public class LocalInferenceDeviceTest {
 @Test public void bundledModelAnswersARealQuestion() throws Exception {
  Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
  assertTrue(LocalAI.diagnostics(c),LocalAI.available(c));
  assertNotEquals("não incluído",LocalAI.modelId(c));
  String result=LocalAI.inference(c,"Responda em português em uma frase, sem pensar em voz alta.","O que faz um compressor de áudio?",64);
  assertNotNull(result);assertTrue("Resposta vazia",result.trim().length()>8);
  assertFalse(result.contains("EMPTY_RESPONSE"));
 }
}
