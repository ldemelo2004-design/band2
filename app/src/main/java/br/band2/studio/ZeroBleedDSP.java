package br.band2.studio;

import java.util.Arrays;

/** Reference-conditioned acoustic cancellation. The filter is trained on the silent
 * calibration ONLY, so it cannot adapt to or learn the singer during the take. */
final class ZeroBleedDSP {
    static final int SR=AudioEngine.SR, CAL=SR*5/2, GAP=SR*3/5, START=CAL+GAP;
    static final int TAPS=768, MAX_LAG=SR*2;
    static final class Result {
        final float[] vocal; final int delay; final double erle,correlation,clipped; final boolean reliable;
        Result(float[] v,int d,double e,double c,double clip,boolean ok){vocal=v;delay=d;erle=e;correlation=c;clipped=clip;reliable=ok;}
    }
    static float sample(float[] x,int i){return i>=0&&i<x.length?x[i]:0;}
    static double correlation(float[] x,float[] y,int delay,int from,int to,int step){
        double xy=0,xx=0,yy=0;
        for(int i=from;i<to&&i+delay<y.length;i+=step){double a=sample(x,i),b=sample(y,i+delay);xy+=a*b;xx+=a*a;yy+=b*b;}
        return xy/Math.sqrt(xx*yy+1e-15);
    }
    static int findDelay(float[] ref,float[] mic){return findDelay(ref,mic,()->false);}
    static int findDelay(float[] ref,float[] mic,java.util.function.BooleanSupplier cancelled){
        int end=Math.min(CAL-SR/5,ref.length),max=Math.min(MAX_LAG,mic.length-end);
        if(end<SR/2||max<0)throw new IllegalArgumentException("Calibração incompleta.");
        // Search a decimated, smoothed reference; refine at full resolution.
        int step=8,n=(end+max+8)/step;
        float[] r=new float[n],m=new float[n];
        for(int i=0;i<n;i++){float a=0,b=0;for(int j=0;j<step;j++){a+=sample(ref,i*step+j);b+=sample(mic,i*step+j);}r[i]=a/step;m[i]=b/step;}
        int coarseEnd=end/step,lag=0;double best=-1;
        for(int k=0;k<=max/step;k++){if((k&127)==0&&(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted()))throw new java.util.concurrent.CancellationException("Recuperação cancelada");double c=Math.abs(correlation(r,m,k,0,coarseEnd,3));if(c>best){best=c;lag=k*step;}}
        best=-1;int fine=lag;
        for(int d=Math.max(0,lag-24);d<=Math.min(max,lag+24);d++){double c=Math.abs(correlation(ref,mic,d,0,end,4));if(c>best){best=c;fine=d;}}
        return fine;
    }
    static Result recover(float[] ref,float[] mic,int takeLength,double strength){return recover(ref,mic,takeLength,strength,()->false);}
    static Result recover(float[] ref,float[] mic,int takeLength,double strength,java.util.function.BooleanSupplier cancelled){
        if(ref.length<START+SR/4||mic.length<START+SR/4)throw new IllegalArgumentException("Gravação incompleta. Aguarde o início do beat.");
        if(!Double.isFinite(strength))throw new IllegalArgumentException("Força inválida.");
        strength=Math.max(0,Math.min(1,strength));
        int lag=findDelay(ref,mic,cancelled);
        // Allow early reflections preceding the strongest correlation peak.
        int delay=Math.max(0,lag-48),trainEnd=Math.min(CAL*3/4,Math.min(ref.length,mic.length-delay));
        double[] h=new double[TAPS];
        // Train NLMS twice on calibration, never on the actual vocal performance.
        for(int pass=0;pass<2;pass++){
            double energy=0;
            for(int i=0;i<trainEnd;i++){if((i&1023)==0&&Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Recuperação cancelada");
                double now=sample(ref,i),old=sample(ref,i-TAPS);
                energy=Math.max(0,energy+now*now-old*old);
                if(i<TAPS||energy<.0005)continue;
                double estimate=0;for(int k=0;k<TAPS;k++)estimate+=h[k]*ref[i-k];
                double error=mic[i+delay]-estimate;
                double mu=.28*error/(energy+.003);
                for(int k=0;k<TAPS;k++)h[k]=Math.max(-2,Math.min(2,h[k]+mu*ref[i-k]));
            }
        }
        // Sparse FIR avoids excessive work on a full song and is independently validated.
        Integer[] order=new Integer[TAPS];for(int i=0;i<TAPS;i++)order[i]=i;
        Arrays.sort(order,(a,b)->Double.compare(Math.abs(h[b]),Math.abs(h[a])));
        int[] taps=new int[96];double[] coeff=new double[96];for(int k=0;k<taps.length;k++){taps[k]=order[k];coeff[k]=h[taps[k]];}
        int validEnd=Math.min(CAL-SR/20,Math.min(ref.length,mic.length-delay));
        double before=0,after=0;
        for(int i=trainEnd;i<validEnd;i++){
            double y=mic[i+delay],p=predict(ref,i,taps,coeff);
            before+=y*y;after+=(y-p)*(y-p);
        }
        double erle=10*Math.log10((before+1e-10)/(after+1e-10));
        double corr=Math.abs(correlation(ref,mic,lag,0,Math.min(CAL-SR/10,ref.length),4));
        boolean reliable=before>1e-5&&erle>=2.0&&Double.isFinite(erle);
        int align=lag-delay;int available=Math.min(takeLength,Math.min(ref.length-START,mic.length-START-lag));
        if(available<SR/4)throw new IllegalArgumentException("Nenhuma tomada completa capturada.");
        float[] out=new float[takeLength];
        int clipped=0;
        // A blockwise reference-coherence safety gate prevents subtraction when
        // the measured local echo estimate is inconsistent with the current mic.
        int block=SR/20;double previous=0;float[] estimates=new float[block];
        // For long takes, FFT overlap-save computes the same calibrated sparse FIR.
        // Short takes and calibration retain the reference direct convolution.
        float[] predictions=reliable&&strength>0&&available>SR*5?predictRange(ref,START+align,available,taps,coeff,cancelled):null;
        for(int from=0;from<available;from+=block){
            int end=Math.min(available,from+block);double xy=0,xx=0,yy=0;
            if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Recuperação cancelada");
            for(int j=from;j<end;j++){int i=START+j+align;double p=!reliable||strength==0?0:predictions!=null?predictions[j]:predict(ref,i,taps,coeff),y=mic[i+delay];estimates[j-from]=(float)p;xy+=p*y;xx+=p*p;yy+=y*y;}
            double g=0;
            if(reliable&&xx>1e-8&&yy>1e-8){
                // Keep a conservative frozen model. Never fit new coefficients to singing.
                double scale=xy/(xx+1e-9),coh=xy/Math.sqrt(xx*yy+1e-12);
                if(scale>.12&&coh>.06)g=strength*Math.max(0,Math.min(1,scale));
            }
            for(int j=from;j<end;j++){
                int i=START+j+align;float raw=mic[i+delay];if(Math.abs(raw)>.985)clipped++;
                double f=Math.min(1,(j-from+1)/128.0),gain=previous+(g-previous)*f;
                out[j]=(float)Math.max(-1,Math.min(1,raw-gain*estimates[j-from]));
            }
            previous=g;
        }
        return new Result(out,lag,erle,corr,clipped/(double)Math.max(1,available),reliable);
    }
    static float[] predictRange(float[] x,int start,int count,int[] taps,double[] coeff,java.util.function.BooleanSupplier cancelled){
        final int n=4096,overlap=TAPS-1,hop=n-overlap;
        double[] hr=new double[n],hi=new double[n],re=new double[n],im=new double[n];
        for(int k=0;k<taps.length;k++)hr[taps[k]]+=coeff[k];
        MusicFeatures.fft(hr,hi);
        float[] result=new float[count];
        for(int offset=0;offset<count;offset+=hop){
            if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Recovery cancelled");
            int origin=start+offset-overlap;
            for(int i=0;i<n;i++){re[i]=sample(x,origin+i);im[i]=0;}
            MusicFeatures.fft(re,im);
            // Inverse FFT via conjugation; output overlap is discarded.
            for(int i=0;i<n;i++){double r=re[i]*hr[i]-im[i]*hi[i],v=re[i]*hi[i]+im[i]*hr[i];re[i]=r;im[i]=-v;}
            MusicFeatures.fft(re,im);
            for(int j=0;j<Math.min(hop,count-offset);j++)result[offset+j]=(float)(re[overlap+j]/n);
        }
        return result;
    }
    static double predict(float[] x,int i,int[] taps,double[] coeff){double y=0;for(int k=0;k<taps.length;k++)y+=coeff[k]*sample(x,i-taps[k]);return y;}
    /** Resample PCM for legacy 22.05 kHz effect chain. Box averaging provides
     * basic anti-aliasing on downsampling; not advertised as studio resampling. */
    static float[] resample(float[] x,int from,int to){
        if(from==to)return x;
        int n=(int)Math.round(x.length*(double)to/from);float[] y=new float[n];double ratio=from/(double)to;
        for(int i=0;i<n;i++){
            double a=i*ratio,b=Math.min(x.length,(i+1)*ratio);
            if(ratio<=1){int j=(int)a;double f=a-j;y[i]=(float)(sample(x,j)*(1-f)+sample(x,Math.min(j+1,x.length-1))*f);}
            else{double sum=0,w=0;for(int j=(int)a;j<Math.ceil(b)&&j<x.length;j++){double q=Math.max(0,Math.min(b,j+1)-Math.max(a,j));sum+=q*x[j];w+=q;}y[i]=(float)(sum/Math.max(1e-9,w));}
        }return y;
    }
    static float[] monitoring(float[] beat,int rate,float gain){
        float[] x=resample(beat,SR,rate),y=new float[x.length];float low=0;double a=1-Math.exp(-2*Math.PI*100/rate);
        for(int i=0;i<x.length;i++){low+=(float)(a*(x[i]-low));y[i]=(float)Math.max(-.85,Math.min(.85,(x[i]-.45*low)*gain));}return y;
    }
}
