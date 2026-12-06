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
    static AudioEngine.Preset review(Context c,AudioEngine.Preset p,AudioEngine.Analysis a,String instruction,boolean instrumentalOnly)throws Exception{
        File binary=new File(c.getApplicationInfo().nativeLibraryDir,"libband2_llama.so");File m=model(c);
        if(!binary.canExecute())throw new IOException("Esta edição não contém o runtime IA. Instale o APK BAND2 AI.");
        if(!m.isFile()){
            File temp=new File(c.getFilesDir(),"bundled.tmp");
            try(InputStream in=c.getAssets().open("producer.gguf");OutputStream out=new BufferedOutputStream(new FileOutputStream(temp))){
                byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
            }catch(IOException e){temp.delete();throw new IOException("Instale o modelo Qwen3 GGUF pelo botão anterior ou use a edição AI Full.",e);}
            if(!temp.renameTo(m)){temp.delete();throw new IOException("Não foi possível extrair o modelo.");}
        }
        String prompt="<|im_start|>system\nYou are a vocal audio engineer. Return only one JSON object with the exact keys highPass, threshold, ratio, drive, delayMix, reverbMix, delayMs. Values must be numeric. Preserve the user's objective. No text. Use the current settings as starting point. <|im_end|>\n<|im_start|>user\nBPM "+a.bpm+"; key "+a.key()+"; input type "+(instrumentalOnly?"instrumental only, no measured vocal; keep compression provisional":"vocal")+"; RMS "+a.rms+"; current "+StudioDSP.json(p)+"; user request: "+instruction.substring(0,Math.min(instruction.length(),500))+" /no_think<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n";
        File output=new File(c.getCacheDir(),"ai-output.txt");
        ProcessBuilder pb=new ProcessBuilder(binary.getAbsolutePath(),"-m",m.getAbsolutePath(),"-p",prompt,"-n","180","-c","1536","-t","3","--temp","0.1","--no-display-prompt","-no-cnv");
        pb.redirectErrorStream(true).redirectOutput(output);Process proc=pb.start();proc.getOutputStream().close();
        try{if(!proc.waitFor(180,TimeUnit.SECONDS)){proc.destroyForcibly();throw new IOException("Tempo limite da IA.");}if(proc.exitValue()!=0)throw new IOException("Falha do runtime local: "+proc.exitValue());}finally{proc.destroy();}
        String text;try(InputStream in=new FileInputStream(output)){byte[] b=new byte[(int)Math.min(256000,output.length())];int n=in.read(b);text=n>0?new String(b,0,n,java.nio.charset.StandardCharsets.UTF_8):"";}
        int end=text.lastIndexOf('}'),start=end<0?-1:text.lastIndexOf('{',end);if(start<0)throw new IOException("A IA não retornou parâmetros válidos. Preset original preservado.");
        return StudioDSP.parse(text.substring(start,end+1));
    }
}
