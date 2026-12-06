package br.band2.studio;

import android.content.Context;
import android.media.*;
import android.net.Uri;
import java.nio.*;
import java.io.*;
import java.util.Arrays;

final class AudioIO {
    static float[] decode(Context ctx,Uri uri)throws IOException{
        MediaExtractor ex=new MediaExtractor();MediaCodec codec=null;
        try{
            if("file".equals(uri.getScheme()))ex.setDataSource(uri.getPath());else ex.setDataSource(ctx,uri,null);MediaFormat fmt=null;
            for(int i=0;i<ex.getTrackCount();i++){
                MediaFormat f=ex.getTrackFormat(i);
                if(f.getString(MediaFormat.KEY_MIME).startsWith("audio/")){fmt=f;ex.selectTrack(i);break;}
            }
            if(fmt==null)throw new IOException("Nenhuma faixa de áudio.");
            if(fmt.containsKey(MediaFormat.KEY_DURATION)&&fmt.getLong(MediaFormat.KEY_DURATION)>AudioEngine.MAX_SECONDS*1000000L)throw new IOException("Esta versão aceita até 300 segundos por arquivo.");
            int rate=fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE),ch=fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT),encoding=2;
            codec=MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));codec.configure(fmt,null,null,0);codec.start();
            int limit=AudioEngine.SR*AudioEngine.MAX_SECONDS;float[] out=new float[Math.min(limit,AudioEngine.SR*15)];int len=0;
            double next=0;long sourceIndex=0;boolean inputDone=false,done=false;
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            int idle=0;
            while(!done){
                if(!inputDone){
                    int index=codec.dequeueInputBuffer(10000);
                    if(index>=0){
                        ByteBuffer b=codec.getInputBuffer(index);b.clear();int sz=ex.readSampleData(b,0);
                        if(sz<0){codec.queueInputBuffer(index,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true;}
                        else {codec.queueInputBuffer(index,0,sz,ex.getSampleTime(),0);ex.advance();}
                    }
                }
                int index=codec.dequeueOutputBuffer(info,10000);
                if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    MediaFormat f=codec.getOutputFormat();rate=f.getInteger(MediaFormat.KEY_SAMPLE_RATE);ch=f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);encoding=f.containsKey(MediaFormat.KEY_PCM_ENCODING)?f.getInteger(MediaFormat.KEY_PCM_ENCODING):2;
                }else if(index>=0){
                    idle=0;ByteBuffer b=codec.getOutputBuffer(index);
                    if(b!=null&&info.size>0){
                        b.position(info.offset);b.limit(info.offset+info.size);b.order(ByteOrder.LITTLE_ENDIAN);
                        int bytes=encoding==4?4:2;
                        if(encoding!=2&&encoding!=4)throw new IOException("Formato PCM não suportado.");
                        while(b.remaining()>=bytes*ch){
                            double sum=0;for(int c=0;c<ch;c++)sum+=encoding==4?b.getFloat():b.getShort()/32768f;
                            while(next<=sourceIndex){
                                if(len>=limit)throw new IOException("Áudio acima do limite de 300 segundos.");if(len>=out.length)out=Arrays.copyOf(out,Math.min(limit,out.length+Math.max(AudioEngine.SR,out.length/2)));
                                out[len++]=(float)(sum/ch);next+=rate/(double)AudioEngine.SR;
                            }
                            sourceIndex++;
                        }
                    }
                    done=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;codec.releaseOutputBuffer(index,false);
                }else if(++idle>1500)throw new IOException("Tempo limite na decodificação.");
            }
            return Arrays.copyOf(out,len);
        }catch(RuntimeException e){throw new IOException("Não foi possível decodificar o áudio.",e);}
        finally{if(codec!=null)try{codec.release();}catch(Exception ignored){}ex.release();}
    }
    static File write(Context ctx,String name,float[] a)throws IOException{
        File f=new File(ctx.getCacheDir(),name+".wav");
        try(OutputStream o=new BufferedOutputStream(new FileOutputStream(f))){AudioEngine.wav(o,a);}return f;
    }
}
