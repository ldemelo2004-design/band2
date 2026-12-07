package br.band2.studio;

import java.util.*;
import java.io.*;

public final class AudioEngine {
    public static final int SR=22050;
    public static final int MAX_SECONDS=300;
    static final String[] NAMES={"C","C#","D","D#","E","F","F#","G","G#","A","A#","B"};
    static final int[] MAJ={0,2,4,5,7,9,11}, MIN={0,2,3,5,7,8,10};
    public static final class Note {
        public final double start,end; public final int midi;
        Note(double s,double e,int m){start=s;end=e;midi=m;}
    }
    public static final class Analysis {
        public double bpm, tempoConfidence, rms, peak, brightness, keyConfidence;
        public int root; public boolean minor; public List<Note> notes=new ArrayList<>();
        public String key(){return NAMES[root]+(minor?" menor":" maior");}
    }
    static double clip(double x,double lo,double hi){return Math.max(lo,Math.min(hi,x));}
    static double hz(int midi){return 440*Math.pow(2,(midi-69)/12.0);}
    static int midi(double hz){return (int)Math.round(69+12*Math.log(hz/440)/Math.log(2));}
    // Normalized autocorrelation, selecting the first strong local maximum.
    static double pitch(float[] a,int start,int length){
        int step=2,n=length/step;
        if(n<400 || start+length>a.length)return 0;
        double avg=0,energy=0;
        for(int i=0;i<n;i++)avg+=a[start+i*step];
        avg/=n;
        for(int i=0;i<n;i++){double v=a[start+i*step]-avg;energy+=v*v;}
        if(energy/n<0.000025)return 0;
        int min=SR/step/850,max=Math.min(n/2,SR/step/65);
        double[] c=new double[max+2],centered=new double[n],prefix=new double[n+1];
        for(int i=0;i<n;i++){centered[i]=a[start+i*step]-avg;prefix[i+1]=prefix[i]+centered[i]*centered[i];}
        double best=0;
        for(int lag=min;lag<=max;lag++){
            double xy=0,xx=prefix[n-lag],yy=prefix[n]-prefix[lag];
            for(int i=0;i<n-lag;i++)xy+=centered[i]*centered[i+lag];
            c[lag]=xy/Math.sqrt(xx*yy+1e-15);best=Math.max(best,c[lag]);
        }
        if(best<0.68)return 0;
        for(int lag=min+1;lag<max;lag++)if(c[lag]>=best*0.92 && c[lag]>=c[lag-1] && c[lag]>c[lag+1]){
            double denom=c[lag-1]-2*c[lag]+c[lag+1];
            double delta=Math.abs(denom)<1e-9?0:0.5*(c[lag-1]-c[lag+1])/denom;
            return SR/(step*(lag+clip(delta,-0.5,0.5)));
        }
        return 0;
    }
    public static Analysis analyze(float[] a){return analyze(a,true);}
    public static Analysis analyze(float[] a,boolean monophonic){
        if(a.length<SR/4)throw new IllegalArgumentException("Áudio muito curto.");
        Analysis out=new Analysis(); double sq=0, diff=0;
        for(int i=0;i<a.length;i++){sq+=a[i]*a[i];out.peak=Math.max(out.peak,Math.abs(a[i]));if(i>0)diff+=Math.abs(a[i]-a[i-1]);}
        out.rms=Math.sqrt(sq/a.length); out.brightness=diff/a.length/Math.max(.0001,out.rms);
        if(out.rms<0.001)throw new IllegalArgumentException("Áudio sem sinal suficiente.");
        int hop=441,win=2048; int frames=(a.length-win)/hop+1; if(frames<1)frames=1;
        double[] onset=new double[frames]; double prev=0;
        int last=-1,count=0; double begin=0; double[] chroma=new double[12];
        for(int f=0;f<frames;f++){
            if((f&63)==0&&Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Análise cancelada");
            int pos=f*hop; double e=0;
            for(int j=pos;j<Math.min(a.length,pos+hop);j++)e+=a[j]*a[j];
            e=Math.log1p(100*Math.sqrt(e/hop));onset[f]=Math.max(0,e-prev);prev=e;
            double p=monophonic?pitch(a,pos,win):0; int m=p>0?midi(p):-1;
            if(m>=0)chroma[Math.floorMod(m,12)]++;
            if(m!=last){
                if(last>=0 && count>=4)out.notes.add(new Note(begin,f*hop/(double)SR,last));
                last=m;count=1;begin=f*hop/(double)SR;
            }else count++;
        }
        if(last>=0&&count>=4)out.notes.add(new Note(begin,frames*hop/(double)SR,last));
        double best=-1,second=-1; int root=0; boolean minor=false;
        for(int r=0;r<12;r++)for(int k=0;k<2;k++){
            int[] scale=k==0?MAJ:MIN;double score=0;
            for(int i=0;i<12;i++){
                boolean in=false;for(int d:scale)if((r+d)%12==i)in=true;
                score+=chroma[i]*(in?1:-1);
            }
            score+=chroma[r]*0.35+chroma[(r+7)%12]*0.15;
            if(score>best){second=best;best=score;root=r;minor=k==1;}else second=Math.max(second,score);
        }
        out.root=root;out.minor=minor;out.keyConfidence=clip((best-second)/Math.max(1,Math.abs(best)),0,1);
        double norm=0;for(double x:onset)norm+=x*x;
        double max=-1; int chosen=0;
        for(int lag=15;lag<=50 && lag<frames/2;lag++){
            double xy=0,xx=0,yy=0;
            for(int i=lag;i<frames;i++){xy+=onset[i]*onset[i-lag];xx+=onset[i]*onset[i];yy+=onset[i-lag]*onset[i-lag];}
            double s=xy/Math.sqrt(xx*yy+1e-12);
            if(s>max){max=s;chosen=lag;}
        }
        out.tempoConfidence=clip(max,0,1);
        out.bpm=chosen>0 && max>.12 && norm>.001?3000.0/chosen:0;
        return out;
    }
    public static final class Preset {
        public final String name; public final double highPass,threshold,ratio,drive,delayMix,reverbMix,delayMs;
        Preset(String n,double h,double t,double r,double d,double dm,double rm,double time){name=n;highPass=h;threshold=t;ratio=r;drive=d;delayMix=dm;reverbMix=rm;delayMs=time;}
        public String guide(){
            return String.format(Locale.US,"%s\nFiltro passa-altas: %.0f Hz\nCompressor: limiar %.1f dBFS, razão %.1f:1\nSaturação nativa: %.2f\nDelay: %.0f ms, mix %.0f%%\nReverb: mix %.0f%%\nBandLab: procure equivalentes disponíveis e ajuste pelos controles reais. Estes são parâmetros BAND2, não uma cadeia BandLab verificada.",name,highPass,threshold,ratio,drive,delayMs,delayMix*100,reverbMix*100);
        }
    }
    public static Preset preset(Analysis a,String style,int variation){
        double tempo=a.bpm>0?a.bpm:120; double level=20*Math.log10(Math.max(.001,a.rms));
        String[] names={"Natural","Melódico","Atmosférico","Presença","Seco","Quente","Eco","Suave","Intenso","Aberto"};
        int v=Math.floorMod(variation,10);
        boolean funk=style.contains("Funk");
        double[] wet={.06,.13,.25,.08,.025,.09,.18,.12,.07,.20};
        return new Preset(names[v],clip(75+25*a.brightness+v*3,70,150),clip(level+4-v*.65,-32,-8),1.8+v*.27,1+(funk?.12:.04)*v,wet[v]*.6,wet[v],60000/tempo*(v%3==0?.5:v%3==1?.75:1));
    }
    public static float[] process(float[] x,Preset p){
        float[] out=new float[x.length];double hp=0,prev=0,env=0;
        double alpha=Math.exp(-2*Math.PI*p.highPass/SR), attack=Math.exp(-1.0/(SR*.008)), release=Math.exp(-1.0/(SR*.09));
        int delay=Math.max(1,(int)(p.delayMs*SR/1000));int r1=(int)(.037*SR),r2=(int)(.071*SR),r3=(int)(.113*SR);
        for(int i=0;i<x.length;i++){
            double h=alpha*(hp+x[i]-prev);prev=x[i];hp=h;
            double abs=Math.abs(h), coeff=abs>env?attack:release;env=coeff*env+(1-coeff)*abs;
            double db=20*Math.log10(Math.max(1e-7,env));double reduction=Math.max(0,db-p.threshold)*(1-1/p.ratio);
            double y=h*Math.pow(10,-reduction/20);y=Math.tanh(y*p.drive)/Math.max(1,p.drive*.8);
            if(i>=delay)y+=out[i-delay]*p.delayMix;
            if(i>=r1)y+=out[i-r1]*p.reverbMix*.45;
            if(i>=r2)y+=out[i-r2]*p.reverbMix*.30;
            if(i>=r3)y+=out[i-r3]*p.reverbMix*.20;
            out[i]=(float)clip(y,-.95,.95);
        }
        return out;
    }
    static int chordFor(Analysis a,double t){
        int[] scale=a.minor?MIN:MAJ;int best=a.root;double score=-1;
        for(int d=0;d<7;d++){
            int root=(a.root+scale[d])%12, third=(a.root+scale[(d+2)%7])%12,fifth=(a.root+scale[(d+4)%7])%12;
            double s=d==0?.18:0;
            for(Note n:a.notes)if(n.start<t+2 && n.end>t){int pc=Math.floorMod(n.midi,12);s+=(pc==root?1.2:pc==third||pc==fifth?1:0)*Math.max(0,Math.min(n.end,t+2)-Math.max(n.start,t));}
            if(s>score){score=s;best=root;}
        }
        return best;
    }
    public static final class Instrumental { public final float[] drums,bass,harmony,melody,mix; Instrumental(int n){drums=new float[n];bass=new float[n];harmony=new float[n];melody=new float[n];mix=new float[n];} }
    public static float[] beat(float[] voice,Analysis a,String style,int variant,double bpm){return instrumental(voice,a,style,variant,bpm).mix;}
    public static Instrumental instrumental(float[] voice,Analysis a,String style,int variant,double bpm){
        bpm=clip(bpm,60,200);Instrumental stems=new Instrumental(voice.length);float[] y=stems.mix; Random rand=new Random(73L+variant*101L+style.hashCode());
        double q=60/bpm; boolean funk=style.contains("Funk"),trap=style.contains("Trap"),drill=style.contains("Drill");
        double anchor=StudioDSP.anchor(a,q);StudioDSP.Grid grid=new StudioDSP.Grid(a,anchor,q);
        int[] scale=a.minor?MIN:MAJ;
        // Harmony follows detected notes in local time windows; pulse stays anchored to first note.
        int cachedBar=-999,root=a.root,third=(root+3)%12,fifth=(root+7)%12;
        double kickPhase=0,bassPhase=0, noisePrev=0;
        for(int i=0;i<y.length;i++){
            double t=i/(double)SR, pos=grid.at(t,q);
            if(pos<0){continue;}
            int bar=(int)Math.floor(pos/4),beat=(int)Math.floor(pos), sub=(int)Math.floor(pos*4);
            double phase=(pos-Math.floor(pos))*q, sphase=(pos*4-sub)*q/4;
            if(bar!=cachedBar){
                cachedBar=bar;root=chordFor(a,anchor+bar*4*q);
                int d=0;while(d<6&&(a.root+scale[d])%12!=root)d++;
                third=(a.root+scale[(d+2)%7])%12;fifth=(a.root+scale[(d+4)%7])%12;
            }
            int b=beat%4;
            double noise=rand.nextDouble()*2-1;double high=noise-noisePrev;noisePrev=noise;
            boolean kick=b==0||b==2||(funk&&b==3)||(variant%3==1&&b==1);
            double k=kick?Math.sin(2*Math.PI*(48*phase+38*(1-Math.exp(-phase*45))/45))*Math.exp(-phase*16)*.31:0;
            double sn=(b==1||b==3)?noise*Math.exp(-phase*26)*.11:0;
            double hat=(sub%2==0||trap||drill)?high*Math.exp(-sphase*80)*.045:0;
            double f=hz(36+root);bassPhase+=2*Math.PI*f/SR;
            double bass=Math.sin(bassPhase)*Math.exp(-phase*(funk?7:2))*.18;
            double pad=0;int[] chord={root,third,fifth};
            double bp=(pos%4)*q, envelope=Math.min(1,bp*8)*Math.exp(-bp*(variant%2==0?.55:.85));
            for(int pc:chord){double w=2*Math.PI*hz(60+pc)*t;pad+=(Math.sin(w)+.12*Math.sin(w*2))*envelope*.045;}
            double pluck=0;if((sub+variant)%4==0){double w=2*Math.PI*hz(72+chord[(sub/4+variant)%3])*t;pluck=Math.sin(w)*Math.exp(-sphase*22)*.035;}
            stems.drums[i]=(float)(k+sn+hat);stems.bass[i]=(float)bass;stems.harmony[i]=(float)pad;stems.melody[i]=(float)pluck;y[i]=(float)clip(k+sn+hat+bass+pad+pluck,-.85,.85);
        }
        return stems;
    }
    public static float[] mix(float[] vocal,float[] instrumental){
        int n=Math.max(vocal.length,instrumental.length);float[] out=new float[n];
        double peak=0;
        for(int i=0;i<n;i++){double v=(i<vocal.length?vocal[i]:0)*.85+(i<instrumental.length?instrumental[i]:0)*.65;out[i]=(float)v;peak=Math.max(peak,Math.abs(v));}
        if(peak>.95)for(int i=0;i<n;i++)out[i]*=(float)(.95/peak);
        return out;
    }
    private static void le(OutputStream o,int n,int bytes)throws IOException{for(int i=0;i<bytes;i++)o.write((n>>(8*i))&255);}
    public static void wav(OutputStream o,float[] a)throws IOException{
        o.write("RIFF".getBytes("US-ASCII"));le(o,36+a.length*2,4);o.write("WAVEfmt ".getBytes("US-ASCII"));
        le(o,16,4);le(o,1,2);le(o,1,2);le(o,SR,4);le(o,SR*2,4);le(o,2,2);le(o,16,2);
        o.write("data".getBytes("US-ASCII"));le(o,a.length*2,4);
        byte[] block=new byte[32768];int used=0;for(float v:a){int s=(int)Math.round(clip(v,-1,1)*32767);block[used++]=(byte)s;block[used++]=(byte)(s>>8);if(used==block.length){o.write(block,0,used);used=0;}}if(used>0)o.write(block,0,used);
    }
}
