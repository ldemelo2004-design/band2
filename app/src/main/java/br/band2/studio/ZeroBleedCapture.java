package br.band2.studio;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.*;
import android.os.SystemClock;
import java.io.*;
import java.util.concurrent.atomic.AtomicReference;

/** Full duplex, file-backed PCM capture. No microphone signal is routed to output. */
final class ZeroBleedCapture {
    interface Listener {void update(String stage,double elapsed,float peak);}
    static final class Take {
        final File directory,raw,reference;final int rate;
        Take(File d,int r){directory=d;rate=r;raw=new File(d,"microfone-original.wav");reference=new File(d,"referencia-monitor.wav");}
    }
    private volatile boolean stop,abort;private volatile AudioRecord input;private volatile AudioTrack output;
    private volatile float peak;private volatile boolean speakerLost;
    void stop(){stop=true;}
    void abort(){abort=true;stop=true;AudioRecord r=input;if(r!=null)try{r.stop();}catch(Exception ignored){}}
    static int chooseRate(){for(int r:new int[]{48000,44100,22050})if(AudioRecord.getMinBufferSize(r,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)>0&&AudioTrack.getMinBufferSize(r,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT)>0)return r;return 0;}
    @SuppressLint("MissingPermission")
    Take record(Context c,File dir,float[] beat,float gain,Listener listener)throws Exception{
        if(c.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)throw new IOException("Permissão de microfone necessária.");
        if(beat.length<ZeroBleedDSP.CAL)throw new IOException("Escolha um beat com pelo menos 2,5 segundos.");
        int rate=chooseRate();if(rate==0)throw new IOException("Áudio duplex não suportado.");
        int pre=(int)Math.round(ZeroBleedDSP.CAL*(double)rate/ZeroBleedDSP.SR),gap=(int)Math.round(ZeroBleedDSP.GAP*(double)rate/ZeroBleedDSP.SR);
        if(dir.getUsableSpace()<((long)beat.length*rate/ZeroBleedDSP.SR+rate*8)*4+20L*1024*1024)throw new IOException("Espaço insuficiente para preservar a gravação.");
        int monitorLength=(int)Math.round(beat.length*(double)rate/ZeroBleedDSP.SR);
        // Low-level deterministic broadband probe, independent of a silent beat intro.
        float[] probe=new float[pre];java.util.Random rng=new java.util.Random(2718);float smooth=0;for(int i=0;i<pre;i++){float x=rng.nextFloat()*2-1;smooth=.48f*smooth+.52f*x;float fade=Math.min(1f,Math.min(i,pre-1-i)/(rate*.08f));probe[i]=smooth*Math.min(.18f,gain*.28f)*fade;}
        int source=MediaRecorder.AudioSource.VOICE_RECOGNITION;
        AudioManager am=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);
        if("true".equals(am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)))source=MediaRecorder.AudioSource.UNPROCESSED;
        AudioDeviceInfo speaker=null;for(AudioDeviceInfo d:am.getDevices(AudioManager.GET_DEVICES_OUTPUTS))if(d.getType()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER){speaker=d;break;}
        if(speaker==null)throw new IOException("Alto-falante interno indisponível.");
        AudioFocusRequest focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
          .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
          .setOnAudioFocusChangeListener(f->{if(f<0)stop=true;}).build();
        if(am.requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED)throw new IOException("Outro aplicativo está usando o áudio.");
        Take take=new Take(dir,rate);AtomicReference<Throwable> error=new AtomicReference<>();Thread capture=null;
        try{
            int chunk=Math.max(256,rate/100);
            input=new AudioRecord.Builder().setAudioSource(source).setAudioFormat(new AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(Math.max(chunk*16,AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)*2)).build();
            output=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()).setAudioFormat(new AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(Math.max(chunk*8,AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT))).setTransferMode(AudioTrack.MODE_STREAM).build();
            if(input.getState()!=AudioRecord.STATE_INITIALIZED||output.getState()!=AudioTrack.STATE_INITIALIZED)throw new IOException("Falha ao inicializar captura e reprodução.");
            if(!output.setPreferredDevice(speaker))throw new IOException("Não foi possível selecionar o alto-falante interno.");
            final AudioRecord rec=input;
            rec.startRecording();if(rec.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException("Microfone não iniciou.");
            capture=new Thread(()->{
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
                try(PcmFile raw=new PcmFile(take.raw,rate)){
                    short[] b=new short[chunk];while(!abort){int n=rec.read(b,0,b.length,AudioRecord.READ_BLOCKING);if(n<0){if(!abort)throw new IOException("Microfone: "+n);break;}if(n>0){raw.write(b,n);float p=0;for(int i=0;i<n;i++)p=Math.max(p,Math.abs(b[i]/32768f));peak=p;}}
                }catch(Throwable e){if(!abort)error.set(e);}
            },"BAND2-mic");capture.start();
            SystemClock.sleep(120);if(stop)throw new IOException("Gravação interrompida antes da calibração.");
            output.play();
            int total=pre+gap+monitorLength, sent=0;float low=0;double filter=1-Math.exp(-2*Math.PI*100/rate);
            try(PcmFile reference=new PcmFile(take.reference,rate)){
                short[] b=new short[chunk];long last=0;
                while(sent<total&&!stop&&error.get()==null){
                    int n=Math.min(chunk,total-sent);for(int i=0;i<n;i++){int pos=sent+i;float s;if(pos<pre)s=probe[pos];else if(pos<pre+gap)s=0;else{double x=(pos-pre-gap)*(double)ZeroBleedDSP.SR/rate;int j=(int)x;float v=beat[Math.min(j,beat.length-1)];float next=beat[Math.min(j+1,beat.length-1)];v+=(next-v)*(float)(x-j);low+=(float)(filter*(v-low));s=(float)Math.max(-.85,Math.min(.85,(v-.45*low)*gain));}b[i]=(short)Math.round(s*32767);}
                    int offset=0;while(offset<n){int written=output.write(b,offset,n-offset,AudioTrack.WRITE_BLOCKING);if(written<=0)throw new IOException("Alto-falante: "+written);reference.write(b,offset,written);offset+=written;sent+=written;}
                    AudioDeviceInfo route=output.getRoutedDevice();if(route!=null&&route.getType()!=AudioDeviceInfo.TYPE_BUILTIN_SPEAKER){speakerLost=true;stop=true;}
                    if(SystemClock.elapsedRealtime()-last>120){
                        last=SystemClock.elapsedRealtime();long played=output.getPlaybackHeadPosition()&0xffffffffL;double elapsed=Math.max(0,(played-pre-gap)/(double)rate);
                        listener.update(played<pre?"Calibrando — fique em silêncio":played<pre+gap?"Prepare-se para cantar":"Gravando — pode cantar",elapsed,peak);
                    }
                }
                // Drain queued audio when the user ends the take or the beat finishes.
                if(!speakerLost&&!abort){long until=SystemClock.elapsedRealtime()+900;while((output.getPlaybackHeadPosition()&0xffffffffL)<sent&&SystemClock.elapsedRealtime()<until)SystemClock.sleep(10);SystemClock.sleep(250);}
                if(error.get()!=null)throw new IOException("Falha na captura",error.get());
                if(speakerLost)throw new IOException("A saída de áudio mudou durante a gravação. Arquivos brutos preservados.");
                try(Writer w=new FileWriter(new File(dir,"captura.txt"))){AudioTimestamp stamp=new AudioTimestamp();boolean ok=output.getTimestamp(stamp);w.write("Taxa: "+rate+" Hz\nQuadros enviados: "+sent+"\nUnderruns: "+output.getUnderrunCount()+"\nTimestamp playback: "+(ok?stamp.framePosition+" / "+stamp.nanoTime:"indisponível")+"\n");}
                if(sent<pre+gap+rate/4)throw new IOException("Gravação curta demais; aguarde a calibração e o beat.");
            }
            return take;
        }finally{
            abort=true;AudioRecord r=input;if(r!=null)try{r.stop();}catch(Exception ignored){}
            if(capture!=null)try{capture.join(3000);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            if(output!=null){try{output.stop();}catch(Exception ignored){}output.release();output=null;}
            if(input!=null){input.release();input=null;}am.abandonAudioFocusRequest(focus);
        }
    }
    static final class PcmFile implements Closeable {
        final RandomAccessFile f;final int rate;long count;
        PcmFile(File file,int rate)throws IOException{this.rate=rate;f=new RandomAccessFile(file,"rw");f.setLength(0);f.write(new byte[44]);}
        private byte[] bytes=new byte[0];void write(short[] x,int n)throws IOException{write(x,0,n);}void write(short[] x,int offset,int n)throws IOException{if(bytes.length<n*2)bytes=new byte[n*2];for(int i=0;i<n;i++){short v=x[offset+i];bytes[2*i]=(byte)v;bytes[2*i+1]=(byte)(v>>8);}f.write(bytes,0,n*2);count+=n;}
        void le(int v)throws IOException{f.writeInt(Integer.reverseBytes(v));}void sh(int v)throws IOException{f.writeShort(Short.reverseBytes((short)v));}
        public void close()throws IOException{try{f.seek(0);f.writeBytes("RIFF");le((int)(36+count*2));f.writeBytes("WAVEfmt ");le(16);sh(1);sh(1);le(rate);le(rate*2);sh(2);sh(16);f.writeBytes("data");le((int)(count*2));}finally{f.close();}}
    }
    static int wavRate(File f)throws IOException{try(RandomAccessFile in=new RandomAccessFile(f,"r")){if(in.length()<44)throw new IOException("WAV incompleto");in.seek(24);return Integer.reverseBytes(in.readInt());}}
    static float[] readResampled(File f,int rate)throws IOException{
        if(rate==ZeroBleedDSP.SR)return read(f,rate);
        // Streaming downsample to avoid holding two 48 kHz song-sized arrays in RAM.
        if(rate<ZeroBleedDSP.SR)return ZeroBleedDSP.resample(read(f,rate),rate,ZeroBleedDSP.SR);
        try(RandomAccessFile in=new RandomAccessFile(f,"r")){
            long n=(in.length()-44)/2;if(n<1||n>(long)rate*(AudioEngine.MAX_SECONDS+10))throw new IOException("PCM inválido.");
            int target=(int)Math.floor(n*(double)ZeroBleedDSP.SR/rate);
            float[] out=new float[target];in.seek(44);byte[] buf=new byte[32768];int at=0;long seen=0;double sum=0,w=0,ratio=rate/(double)ZeroBleedDSP.SR;
            while(seen<n&&at<target){int k=(int)Math.min(buf.length,(n-seen)*2);in.readFully(buf,0,k);for(int i=0;i<k&&at<target;i+=2){float x=(short)((buf[i]&255)|(buf[i+1]<<8))/32768f;double left=1;
                while(left>1e-9&&at<target){double part=Math.min(left,ratio-w);sum+=x*part;w+=part;left-=part;if(w>=ratio-1e-8){out[at++]=(float)(sum/ratio);sum=0;w=0;}}seen++;}}
            return out;
        }
    }
    static float[] read(File f,int rate)throws IOException{
        try(RandomAccessFile in=new RandomAccessFile(f,"r")){
            long n=(in.length()-44)/2;if(n<1||n>(long)rate*(AudioEngine.MAX_SECONDS+10))throw new IOException("Arquivo PCM inválido.");
            in.seek(44);float[] a=new float[(int)n];byte[] b=new byte[32768];int at=0;while(at<a.length){int k=Math.min(b.length,(a.length-at)*2);in.readFully(b,0,k);for(int i=0;i<k;i+=2)a[at++]=(short)((b[i]&255)|(b[i+1]<<8))/32768f;}return a;
        }
    }
}
