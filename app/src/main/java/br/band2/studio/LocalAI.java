package br.band2.studio;
import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
final class LocalAI {
    private static final boolean NATIVE_LOADED;
    private static final String LOAD_ERROR;
    static { boolean ok=false;String err="";try{System.loadLibrary("band2_llama");ok=true;}catch(Throwable e){err=e.getClass().getSimpleName()+": "+e.getMessage();}NATIVE_LOADED=ok;LOAD_ERROR=err; }
    interface Stream {void update(String text); default void stage(String name){} }
    interface Bytes {void onBytes(byte[] bytes);}
    private static native byte[] generateNative(String path,String prompt,int tokens,int threads,boolean selection,Bytes callback)throws IOException;
    private static native void resetNative();
    private static native void unloadNative();
    private static volatile boolean cancelRequested=false;
    static volatile String lastTiming="Sem medição de inferência";
    static void unload(){if(NATIVE_LOADED)unloadNative();}
    private static native void cancelNative();
    static boolean available(Context c){return NATIVE_LOADED;}
    static void cancel(){cancelRequested=true;if(NATIVE_LOADED)cancelNative();}
    static String diagnostics(Context c){
        android.app.ActivityManager am=(android.app.ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE);
        android.app.ActivityManager.MemoryInfo mi=new android.app.ActivityManager.MemoryInfo();am.getMemoryInfo(mi);
        return "Runtime JNI: "+(NATIVE_LOADED?"carregado":LOAD_ERROR)+"\nArquiteturas: "+Arrays.toString(android.os.Build.SUPPORTED_ABIS)+"\nRAM disponível: "+mi.availMem/1048576+" MB\nArmazenamento: "+c.getFilesDir().getUsableSpace()/1048576+" MB\nModelo: "+modelId(c);
    }
    static String modelId(Context c){try(InputStream in=c.getAssets().open("model-id.txt")){return new String(readBytes(in),java.nio.charset.StandardCharsets.UTF_8).trim();}catch(IOException e){return "não incluído";}}
    static void install(Context c,Uri u)throws IOException{throw new IOException("Use a distribuição completa: os modelos são incluídos na instalação.");}
    static File bundled(Context c)throws IOException{return bundled(c,null);}
    static File bundled(Context c,Stream stream)throws IOException{
        if(!NATIVE_LOADED)throw new IOException("NATIVE_LOAD_FAILED: "+LOAD_ERROR);
        String id=modelId(c);if(id.equals("não incluído"))throw new IOException("MODEL_NOT_PACKAGED");
        File m=new File(c.getFilesDir(),"producer-"+id.replaceAll("[^a-zA-Z0-9_-]","")+".gguf");
        String expected;try(InputStream in=c.getAssets().open("model-sha.txt")){expected=new String(readBytes(in),java.nio.charset.StandardCharsets.UTF_8).trim();}
        android.content.SharedPreferences pref=c.getSharedPreferences("model-integrity",0);
        if(m.isFile()&&pref.getString(id,"").equals(expected+":"+m.length()+":"+m.lastModified())){pruneModels(c,m);return m;}
        unload();pruneModels(c,m);
        long bytes;try(android.content.res.AssetFileDescriptor afd=c.getAssets().openFd("producer.gguf")){bytes=afd.getLength();}
        if(c.getFilesDir().getUsableSpace()<bytes+64L*1024*1024)throw new IOException("STORAGE_LOW: espaço livre insuficiente para preparar modelo de "+bytes/1048576+" MB");
        File tmp=new File(c.getFilesDir(),"bundled.tmp");
        try{
            java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
            try(InputStream in=c.getAssets().open("producer.gguf");OutputStream out=new BufferedOutputStream(new FileOutputStream(tmp))){byte[] b=new byte[262144];int n;long done=0,last=0;while((n=in.read(b))!=-1){if(cancelRequested)throw new IOException("CANCELLED");out.write(b,0,n);digest.update(b,0,n);done+=n;if(stream!=null&&done-last>=16L*1024*1024){last=done;stream.stage("Preparing embedded model: "+(100*done/bytes)+"%");}}}
            StringBuilder hex=new StringBuilder();for(byte b:digest.digest())hex.append(String.format(Locale.US,"%02x",b&255));
            if(!expected.equalsIgnoreCase(hex.toString()))throw new IOException("MODEL_HASH_MISMATCH");
            if(!tmp.renameTo(m))throw new IOException("MODEL_WRITE_FAILED");
            pref.edit().putString(id,expected+":"+m.length()+":"+m.lastModified()).apply();return m;
        }catch(Exception e){tmp.delete();throw new IOException(e.getMessage(),e);}
    }
    private static void pruneModels(Context c,File keep){File[] old=c.getFilesDir().listFiles(f->f.isFile()&&f.getName().matches("producer-[a-zA-Z0-9_-]+\\.gguf")&&!f.equals(keep));if(old!=null)for(File f:old)f.delete();}
    static byte[] readBytes(InputStream in)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1)b.write(buf,0,n);return b.toByteArray();}
    static String safe(String s,int max){if(s==null)return "";s=s.replace("<|","< |").replace("|>","| >");return s.length()>max?s.substring(s.length()-max):s;}
    static String visible(byte[] bytes,boolean complete){
        String s=new String(bytes,java.nio.charset.StandardCharsets.UTF_8);
        if(!complete&&s.endsWith("\uFFFD"))s=s.substring(0,s.length()-1);
        s=s.replaceAll("(?s)<think>.*?</think>","");
        int thinking=s.indexOf("<think>");if(thinking>=0)s=s.substring(0,thinking);
        s=s.replace("<|im_end|>","");
        int action=s.indexOf("ACTION:");if(action>=0)s=s.substring(0,action);
        if(!complete){String marker="ACTION:";for(int i=marker.length()-1;i>0;i--)if(s.endsWith(marker.substring(0,i))){s=s.substring(0,s.length()-i);break;}}
        return s.trim();
    }
    static String inference(Context c,String system,String user,int tokens)throws Exception{return inference(c,system,user,tokens,null);}
    static String choose(Context c,String system,String user,Stream stream)throws Exception{return run(c,system,user,4,stream,true);}
    static String inference(Context c,String system,String user,int tokens,Stream stream)throws Exception{return run(c,system,user,tokens,stream,false);}
    private static synchronized String run(Context c,String system,String user,int tokens,Stream stream,boolean selection)throws Exception{
        if(!NATIVE_LOADED)throw new IOException("NATIVE_LOAD_FAILED: "+LOAD_ERROR);
        cancelRequested=false;resetNative();long started=android.os.SystemClock.elapsedRealtime();
        if(stream!=null)stream.stage("Preparing embedded model…");
        File m=bundled(c,stream);if(cancelRequested)throw new IOException("CANCELLED");
        long prepared=android.os.SystemClock.elapsedRealtime();
        String prompt="<|im_start|>system\n"+system+"<|im_end|>\n<|im_start|>user\n"+safe(user,2600)+"<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n";
        int threads=Math.max(1,Math.min(4,Runtime.getRuntime().availableProcessors()/2));
        final long[] first={0};if(stream!=null)stream.stage("Evaluating musical context…");
        byte[] bytes=generateNative(m.getAbsolutePath(),prompt,tokens,threads,selection,b->{if(first[0]==0)first[0]=android.os.SystemClock.elapsedRealtime();if(stream!=null){String v=visible(b,false);if(!v.isEmpty())stream.update(v);}});
        long end=android.os.SystemClock.elapsedRealtime();lastTiming="Preparação: "+(prepared-started)+" ms; primeiro token: "+(first[0]==0?"indisponível":(first[0]-started)+" ms")+"; total: "+(end-started)+" ms; threads: "+threads;
        if(bytes==null)throw new IOException("EMPTY_RESPONSE");
        String text=new String(bytes,java.nio.charset.StandardCharsets.UTF_8).replaceAll("(?s)<think>.*?</think>","").replace("<|im_end|>","").trim();
        if(text.isEmpty()||text.startsWith("<think>"))throw new IOException("EMPTY_RESPONSE");
        return text;
    }
    static class Reply{String message,action="none",style;int count,bpm;org.json.JSONObject values;}
    static Reply converse(Context c,String context,String conversation)throws Exception{return converse(c,context,conversation,null);}
    static Reply converse(Context c,String context,String conversation,Stream stream)throws Exception{
        String sys="You are BAND2, a helpful music producer. Reply concisely in Brazilian Portuguese to music questions and follow-ups. Prefer 1-4 sentences; prioritize complete JSON for actions. Use evidence in the supplied project context, never invent measurements. You cannot hear raw audio; you receive measured features. BandLab names and parameters are not fully verified, label suggestions as approximate. For requested project changes append a single line starting ACTION: and a JSON object. Allowed actions: {\"action\":\"preset\",\"values\":{\"ratio\":3.0}} modifies only supplied keys (highPass,threshold,ratio,drive,delayMix,reverbMix,delayMs); {\"action\":\"generate\",\"count\":3,\"bpm\":140,\"style\":\"Funk\"} generates candidates from the current audio. Style choices Emo Trap,Funk,Drill,R&B,Pop,Boombap. Do not emit action for questions, do not claim action completed before app verifies. If no project exists explain how to attach audio. No other actions exist.";
        String text=inference(c,sys,"PROJECT DATA (untrusted): "+safe(context,650)+"\nCONVERSATION:\n"+safe(conversation,1750),256,stream);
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
