package br.band2.studio;
import java.io.*;
import java.util.*;
import org.json.*;

final class StudioDSP {
    static double anchor(AudioEngine.Analysis a,double q){
        if(a.notes.isEmpty())return 0;
        double x=0,y=0;for(AudioEngine.Note n:a.notes){double p=2*Math.PI*n.start/q;x+=Math.cos(p);y+=Math.sin(p);}
        double p=Math.atan2(y,x)/(2*Math.PI)*q;return p<0?p+q:p;
    }
    // Smooth, bounded timing correction anchored to detected vocal phrase starts.
    static final class Grid {
        final double[] times,beats;
        Grid(AudioEngine.Analysis a,double anchor,double q){
            ArrayList<Double> t=new ArrayList<>(),b=new ArrayList<>();
            t.add(anchor);b.add(0.0);double last=anchor,lb=0;
            for(AudioEngine.Note n:a.notes){
                double pos=(n.start-anchor)/q, target=Math.rint(pos);
                if(n.start-last<q*2||target-lb<2||Math.abs(target-pos)>.23)continue;
                double slope=(n.start-last)/((target-lb)*q);if(slope<.86||slope>1.14)continue;
                t.add(n.start);b.add(target);last=n.start;lb=target;
            }
            times=new double[t.size()];beats=new double[t.size()];for(int i=0;i<t.size();i++){times[i]=t.get(i);beats[i]=b.get(i);}
        }
        double at(double time,double q){int i=Arrays.binarySearch(times,time);if(i>=0)return beats[i];i=-i-2;if(i<0)return(time-times[0])/q;if(i>=times.length-1)return beats[i]+(time-times[i])/q;return beats[i]+(time-times[i])*(beats[i+1]-beats[i])/(times[i+1]-times[i]);}
    }
    static int nearest(int midi,AudioEngine.Analysis a){
        int[] scale=a.minor?AudioEngine.MIN:AudioEngine.MAJ;
        int best=midi,dist=100;
        for(int i=midi-3;i<=midi+3;i++)for(int d:scale)if(Math.floorMod(i-a.root,12)==d&&Math.abs(i-midi)<dist){best=i;dist=Math.abs(i-midi);}
        return best;
    }
    // Windowed pitch-synchronous overlap-add for monophonic voiced regions.
    static float[] tune(float[] x,AudioEngine.Analysis a,double strength){
        if(strength<=0||a.notes.isEmpty())return x.clone();
        float[] out=x.clone();int sr=AudioEngine.SR;
        for(AudioEngine.Note n:a.notes){
            int from=Math.max(0,(int)(n.start*sr)),to=Math.min(x.length,(int)(n.end*sr));
            if(to-from<2048)continue;
            double f=AudioEngine.pitch(x,from+(to-from-2048)/2,2048);
            if(f<=0)continue;
            double ratio=Math.pow(AudioEngine.hz(nearest(n.midi,a))/f,strength);
            ratio=AudioEngine.clip(ratio,.85,1.18);
            if(Math.abs(ratio-1)<.003)continue;
            int oldPeriod=(int)Math.round(sr/f),newPeriod=Math.max(16,(int)Math.round(oldPeriod/ratio));
            if(oldPeriod<16||oldPeriod>400)continue;
            int len=to-from;float[] sums=new float[len],weights=new float[len];
            int first=from+oldPeriod;int mark=first;float best=-2;
            for(int i=first;i<Math.min(to-oldPeriod,first+oldPeriod);i++)if(x[i]>best){best=x[i];mark=i;}
            for(int dest=mark;dest<to-oldPeriod;dest+=newPeriod){
                int predicted=mark+(int)Math.round((dest-mark)/(double)oldPeriod)*oldPeriod;
                int src=predicted;float peak=-2;
                for(int i=Math.max(from+oldPeriod,predicted-oldPeriod/5);i<Math.min(to-oldPeriod,predicted+oldPeriod/5+1);i++)if(x[i]>peak){peak=x[i];src=i;}
                if(src-oldPeriod<from||src+oldPeriod>=to)continue;
                for(int j=-oldPeriod;j<=oldPeriod;j++){int k=dest+j-from;if(k<0||k>=len)continue;float w=(float)(.5+.5*Math.cos(Math.PI*j/oldPeriod));sums[k]+=x[src+j]*w;weights[k]+=w;}
            }
            int fade=Math.min(220,len/4);
            for(int i=0;i<len;i++)if(weights[i]>.1){double w=Math.min(1,Math.min(i,len-1-i)/(double)Math.max(1,fade));out[from+i]=(float)(x[from+i]*(1-w)+sums[i]/weights[i]*w);}
        }
        return out;
    }
    static double[] values(AudioEngine.Preset p){return new double[]{p.highPass,p.threshold,p.ratio,p.drive,p.delayMix,p.reverbMix,p.delayMs};}
    static AudioEngine.Preset valid(String name,double[] v){
        if(v.length!=7)throw new IllegalArgumentException("Parâmetros incompletos");
        for(double x:v)if(!Double.isFinite(x))throw new IllegalArgumentException("Parâmetro inválido");
        return new AudioEngine.Preset(name,AudioEngine.clip(v[0],40,250),AudioEngine.clip(v[1],-55,0),AudioEngine.clip(v[2],1,12),AudioEngine.clip(v[3],.5,4),AudioEngine.clip(v[4],0,.45),AudioEngine.clip(v[5],0,.5),AudioEngine.clip(v[6],20,1500));
    }
    static AudioEngine.Preset withTempo(AudioEngine.Preset p,double bpm){double[] v=values(p);v[6]=30000/bpm;return valid(p.name,v);}
    static AudioEngine.Preset optimize(float[] x,AudioEngine.Preset p){
        double[] v=values(p);AudioEngine.Analysis a=AudioEngine.analyze(x);double level=20*Math.log10(Math.max(.00001,a.rms));
        v[1]=Math.min(-6,level+3);v[2]=AudioEngine.clip(2+Math.max(0,20*Math.log10(a.peak/a.rms)-9)/5,1.5,5);
        if(a.brightness>.7){v[3]=Math.min(1.05,v[3]);v[5]*=.85;}return valid(p.name+" • otimizado",v);
    }
    static AudioEngine.Preset match(float[] dry,float[] ref,AudioEngine.Preset p){
        AudioEngine.Analysis d=AudioEngine.analyze(dry),r=AudioEngine.analyze(ref);double[] v=values(p);
        v[0]=AudioEngine.clip(v[0]+(r.brightness-d.brightness)*65,55,200);
        double dc=20*Math.log10(d.peak/d.rms),rc=20*Math.log10(r.peak/r.rms);
        v[2]=AudioEngine.clip(v[2]+(dc-rc)/4,1,7);v[1]=20*Math.log10(d.rms)+3;
        return valid(p.name+" • aproximação tonal/dinâmica",v);
    }
    static AudioEngine.Preset command(AudioEngine.Preset p,String command){
        String s=command.toLowerCase(Locale.ROOT);double[] v=values(p);boolean changed=false;
        if(s.contains("seco")||s.contains("menos reverb")||s.contains("menos eco")){v[4]*=.5;v[5]*=.5;changed=true;}
        if(s.contains("atmosf")||s.contains("mais reverb")||s.contains("triste")){v[5]+=.12;v[4]+=.05;changed=true;}
        if(s.contains("quente")||s.contains("satura")){v[3]+=.35;changed=true;}
        if(s.contains("natural")||s.contains("limpo")){v[3]=1;v[2]=2;v[5]*=.7;changed=true;}
        if(s.contains("abafad")||s.contains("presença")){v[0]+=25;changed=true;}
        if(s.contains("comprim")||s.contains("compress")){v[2]+=1;changed=true;}
        return changed?valid(p.name+" • revisão",v):p;
    }
    static float[] mix(float[] v,float[] b,double vg,double bg){
        float[] y=new float[Math.max(v.length,b.length)];double peak=0;
        for(int i=0;i<y.length;i++){y[i]=(float)((i<v.length?v[i]*vg:0)+(i<b.length?b[i]*bg:0));peak=Math.max(peak,Math.abs(y[i]));}
        if(peak>.96)for(int i=0;i<y.length;i++)y[i]*=.96/peak;return y;
    }
    static float[] master(float[] x){
        float[] y=new float[x.length];double sq=0,peak=0;
        for(float v:x){sq+=v*v;peak=Math.max(peak,Math.abs(v));}
        double gain=Math.min(2.0,.17/Math.max(.001,Math.sqrt(sq/Math.max(1,x.length))));
        for(int i=0;i<x.length;i++)y[i]=(float)(Math.tanh(x[i]*gain*1.15)/Math.tanh(1.15)*.95);
        for(int i=0;i<y.length;i++)y[i]=(float)AudioEngine.clip(y[i],-.95,.95);
        return y;
    }
    static String bandlab(AudioEngine.Preset p,AudioEngine.Analysis a){
        return String.format(Locale.US,"\nBANDLAB — equivalentes aproximados (confirme no aplicativo):\nAutoPitch: tonalidade %s; intensidade a gosto.\nGraphic EQ: reduza 100 Hz para aproximar o passa-altas (não idêntico).\nStudio Reverb: Mix %.0f%% como ponto de partida.\nFBK Compressor e Delay/D-Delay Pro: ajuste pela redução de ganho e tempo desejados, se disponíveis.\nNão há importação automática verificada. Parâmetros e disponibilidade gratuita podem variar.\nFontes: bandlab.com/fx e help.bandlab.com/hc/en-us/articles/360034710974",a.notes.isEmpty()&&a.keyConfidence<.04?"indeterminada":a.key(),p.reverbMix*100);
    }
    static String json(AudioEngine.Preset p){return String.format(Locale.US,"{\"schema\":1,\"name\":%s,\"highPass\":%.4f,\"threshold\":%.4f,\"ratio\":%.4f,\"drive\":%.4f,\"delayMix\":%.4f,\"reverbMix\":%.4f,\"delayMs\":%.4f}",JSONObject.quote(p.name),p.highPass,p.threshold,p.ratio,p.drive,p.delayMix,p.reverbMix,p.delayMs);}
    static AudioEngine.Preset parse(String s)throws Exception{
        JSONObject o=new JSONObject(s);return valid(o.optString("name","Preset revisado"),new double[]{o.getDouble("highPass"),o.getDouble("threshold"),o.getDouble("ratio"),o.getDouble("drive"),o.getDouble("delayMix"),o.getDouble("reverbMix"),o.getDouble("delayMs")});
    }
    static void var(DataOutputStream o,int value)throws IOException{
        int buffer=value&127;while((value>>=7)>0){buffer<<=8;buffer|=(value&127)|128;}while(true){o.writeByte(buffer&255);if((buffer&128)!=0)buffer>>=8;else break;}
    }
    static void midi(OutputStream dest,AudioEngine.Analysis a,double bpm)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();DataOutputStream t=new DataOutputStream(bytes);
        int tempo=(int)(60000000/bpm);t.write(new byte[]{0,(byte)255,81,3,(byte)(tempo>>16),(byte)(tempo>>8),(byte)tempo});
        int last=0;for(AudioEngine.Note n:a.notes){int start=Math.max(last,(int)Math.round(n.start*bpm/60*480)),end=Math.max(start+1,(int)Math.round(n.end*bpm/60*480));var(t,start-last);t.writeByte(0x90);t.writeByte(n.midi);t.writeByte(90);var(t,end-start);t.writeByte(0x80);t.writeByte(n.midi);t.writeByte(0);last=end;}
        t.write(new byte[]{0,(byte)255,47,0});DataOutputStream o=new DataOutputStream(dest);o.writeBytes("MThd");o.writeInt(6);o.writeShort(0);o.writeShort(1);o.writeShort(480);o.writeBytes("MTrk");o.writeInt(bytes.size());bytes.writeTo(o);
    }
    static class Project {float[] source,beat;AudioEngine.Preset preset;double bpm;String genre;}
    static void save(File dir,float[] source,float[] beat,AudioEngine.Preset p,double bpm,String genre)throws Exception{
        File tmp=new File(dir,"project.tmp"),dest=new File(dir,"project.bin");
        try(DataOutputStream o=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))){o.writeInt(1);o.writeDouble(bpm);o.writeUTF(genre);o.writeUTF(json(p));for(float[] x:new float[][]{source,beat}){o.writeInt(x.length);for(float v:x)o.writeFloat(v);}}
        if(!tmp.renameTo(dest))throw new IOException("Falha ao salvar projeto");
    }
    static Project open(File dir)throws Exception{
        Project p=new Project();try(DataInputStream i=new DataInputStream(new BufferedInputStream(new FileInputStream(new File(dir,"project.bin"))))){
            if(i.readInt()!=1)throw new IOException("Versão de projeto desconhecida");p.bpm=i.readDouble();p.genre=i.readUTF();p.preset=parse(i.readUTF());float[][] a=new float[2][];
            for(int k=0;k<2;k++){int n=i.readInt();if(n<=0||n>AudioEngine.MAX_SECONDS*AudioEngine.SR)throw new IOException("Projeto inválido");a[k]=new float[n];for(int j=0;j<n;j++)a[k][j]=i.readFloat();}p.source=a[0];p.beat=a[1];
        }return p;
    }
}
