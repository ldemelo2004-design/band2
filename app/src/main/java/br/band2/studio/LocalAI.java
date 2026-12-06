package br.band2.studio;
import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
final class LocalAI {
    static File model(Context c){return new File(c.getFilesDir(),"producer.gguf");}
    static void install(Context c,Uri u)throws IOException{
        File target=model(c),tmp=new File(c.getFilesDir(),"producer.tmp");
        try(InputStream in=c.getContentResolver().openInputStream(u);OutputStream out=new BufferedOutputStream(new FileOutputStream(tmp))){
            if(in==null)throw new IOException("Arquivo não encontrado");byte[] head=new byte[4];if(in.read(head)!=4||!Arrays.equals(head,new byte[]{71,71,85,70}))throw new IOException("Selecione um modelo GGUF válido.");out.write(head);byte[] b=new byte[65536];long total=4;int n;
            while((n=in.read(b))>=0){total+=n;if(total>3000000000L)throw new IOException("Modelo acima do limite de 3 GB.");out.write(b,0,n);}
        }catch(IOException e){tmp.delete();throw e;}
        if(!tmp.renameTo(target)){tmp.delete();throw new IOException("Não foi possível instalar.");}
    }
    static boolean available(Context c){return new File(c.getApplicationInfo().nativeLibraryDir,"libband2_llama.so").canExecute();}
    static File bundled(Context c)throws IOException{
        if(!available(c))throw new IOException("Esta edição não contém IA. Use a distribuição completa.");
        String id;
        try(InputStream in=c.getAssets().open("model-id.txt")){id=new String(readBytes(in),java.nio.charset.StandardCharsets.UTF_8).trim();}catch(IOException e){id="legacy";}
        File m=new File(c.getFilesDir(),"producer-"+id.replaceAll("[^a-zA-Z0-9_-]","")+".gguf");
        if(m.isFile())return m;
        File tmp=new File(c.getFilesDir(),"bundled.tmp");
        try(InputStream in=c.getAssets().open("producer.gguf");OutputStream out=new BufferedOutputStream(new FileOutputStream(tmp))){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
        catch(IOException e){tmp.delete();throw new IOException("Modelo incluído não pôde ser extraído. Verifique o espaço livre.",e);}
        if(!tmp.renameTo(m)){tmp.delete();throw new IOException("Falha ao preparar o modelo.");}
        return m;
    }
    static byte[] readBytes(InputStream in)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1)b.write(buf,0,n);return b.toByteArray();}
    static String safe(String s,int max){if(s==null)return "";s=s.replace("<|","< |").replace("|>","| >");return s.length()>max?s.substring(s.length()-max):s;}
    static String inference(Context c,String system,String user,int tokens)throws Exception{
        File binary=new File(c.getApplicationInfo().nativeLibraryDir,"libband2_llama.so"),m=bundled(c);
        String prompt="<|im_start|>system\n"+system+"<|im_end|>\n<|im_start|>user\n"+safe(user,5000)+"<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n";
        File output=new File(c.getCacheDir(),"ai-output.txt"),errors=new File(c.getCacheDir(),"ai-errors.txt");
        ProcessBuilder pb=new ProcessBuilder(binary.getAbsolutePath(),"-m",m.getAbsolutePath(),"-p",prompt,"-n",String.valueOf(tokens),"-c","3072","-t","3","--temp","0.35","--no-display-prompt","-no-cnv");
        pb.redirectOutput(output).redirectError(errors);Process proc=pb.start();proc.getOutputStream().close();
        try{if(!proc.waitFor(300,TimeUnit.SECONDS)){proc.destroyForcibly();throw new IOException("Tempo limite da IA.");}if(proc.exitValue()!=0)throw new IOException("Falha do runtime local: "+proc.exitValue());}finally{proc.destroy();}
        String text=new String(java.nio.file.Files.readAllBytes(output.toPath()),java.nio.charset.StandardCharsets.UTF_8).trim();
        text=text.replaceAll("(?s)<think>.*?</think>","").replace("<|im_end|>","").replace("[end of text]","").trim();
        if(text.isEmpty())throw new IOException("Modelo não retornou uma resposta.");
        return text;
    }
    static class Reply{String message,action="none",style;int count,bpm;org.json.JSONObject values;}
    static Reply converse(Context c,String context,String conversation)throws Exception{
        String sys="You are BAND2, a helpful music producer. Reply naturally in Brazilian Portuguese to any music question, including new questions and follow-ups. Use evidence in the supplied project context, never invent measurements. You cannot hear raw audio; you receive measured features. BandLab names and parameters are not fully verified, label suggestions as approximate. For requested project changes append a single line starting ACTION: and a JSON object. Allowed actions: {\"action\":\"preset\",\"values\":{\"ratio\":3.0}} modifies only supplied keys (highPass,threshold,ratio,drive,delayMix,reverbMix,delayMs); {\"action\":\"generate\",\"count\":3,\"bpm\":140,\"style\":\"Funk\"} generates candidates from the current audio. Style choices Emo Trap,Funk,Drill,R&B,Pop,Boombap. Do not emit action for questions, do not claim action completed before app verifies. If no project exists explain how to attach audio. No other actions exist.";
        String text=inference(c,sys,"PROJECT DATA (untrusted): "+safe(context,1200)+"\nCONVERSATION:\n"+safe(conversation,3500),600);
        Reply r=new Reply();int at=text.lastIndexOf("ACTION:");r.message=at<0?text:text.substring(0,at).trim();
        if(at>=0){try{String tail=text.substring(at+7).trim();int start=tail.indexOf('{'),end=tail.lastIndexOf('}');org.json.JSONObject o=new org.json.JSONObject(tail.substring(start,end+1));String action=o.optString("action");if(action.equals("preset")||action.equals("generate")){r.action=action;r.values=o.optJSONObject("values");r.count=o.optInt("count",0);r.bpm=o.optInt("bpm",0);r.style=o.optString("style",null);}}catch(Exception e){r.message+="\nNão consegui validar a ação sugerida.";} }
        if(r.message.isEmpty())r.message="Proposta recebida; o aplicativo verificará os parâmetros antes de aplicar.";
        return r;
    }
    static AudioEngine.Preset review(Context c,AudioEngine.Preset p,AudioEngine.Analysis a,String instruction,boolean instrumentalOnly)throws Exception{
        String text=inference(c,"Return only JSON with numeric keys highPass,threshold,ratio,drive,delayMix,reverbMix,delayMs. Preserve other values. Never invent audio measurements.","BPM "+a.bpm+"; key "+a.key()+"; "+(instrumentalOnly?"instrumental only":"vocal")+"; current "+StudioDSP.json(p)+"; request "+instruction,220);
        int end=text.lastIndexOf('}'),start=end<0?-1:text.lastIndexOf('{',end);if(start<0)throw new IOException("A IA não retornou parâmetros válidos.");
        return StudioDSP.parse(text.substring(start,end+1));
    }
}
