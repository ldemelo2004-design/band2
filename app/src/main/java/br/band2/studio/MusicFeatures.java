package br.band2.studio;
import java.util.*;
final class MusicFeatures {
    static final class Result {
        double lowRatio,midRatio,highRatio,centroid,flatness,keyConfidence; int root;boolean minor;
        String key(){return AudioEngine.NAMES[root]+(minor?" menor":" maior");}
        String summary(){return String.format(Locale.US,"Espectro: graves %.0f%% • médios %.0f%% • agudos %.0f%%\nCentroide: %.0f Hz • planicidade %.3f",lowRatio*100,midRatio*100,highRatio*100,centroid,flatness);}
    }
    static void fft(double[] re,double[] im){
        int n=re.length;
        for(int i=1,j=0;i<n;i++){int bit=n>>1;while((j&bit)!=0){j^=bit;bit>>=1;}j^=bit;if(i<j){double t=re[i];re[i]=re[j];re[j]=t;}}
        for(int len=2;len<=n;len<<=1){double ang=-2*Math.PI/len,wr0=Math.cos(ang),wi0=Math.sin(ang);for(int i=0;i<n;i+=len){double wr=1,wi=0;for(int j=0;j<len/2;j++){int u=i+j,v=u+len/2;double ar=re[v]*wr-im[v]*wi,ai=re[v]*wi+im[v]*wr;re[v]=re[u]-ar;im[v]=im[u]-ai;re[u]+=ar;im[u]+=ai;double t=wr*wr0-wi*wi0;wi=wr*wi0+wi*wr0;wr=t;}}}
    }
    static Result analyze(float[] a){
        int n=4096,hop=Math.max(2048,a.length/220);double[] re=new double[n],im=new double[n],chroma=new double[12],window=new double[n];for(int i=0;i<n;i++)window[i]=.5-.5*Math.cos(2*Math.PI*i/(n-1));
        double lo=0,mi=0,hi=0,cent=0,total=0,flat=0;int frames=0;Result r=new Result();
        for(int off=0;off<a.length;off+=hop){Arrays.fill(im,0);for(int i=0;i<n;i++)re[i]=(off+i<a.length?a[off+i]:0)*window[i];fft(re,im);double log=0,mean=0;
            for(int k=1;k<n/2;k++){double f=k*AudioEngine.SR/(double)n,p=re[k]*re[k]+im[k]*im[k];total+=p;cent+=p*f;log+=Math.log(p+1e-12);mean+=p;
                if(f<250)lo+=p;else if(f<4000)mi+=p;else hi+=p;
                if(f>=65&&f<2300&&k>1&&k<n/2-1&&p>re[k-1]*re[k-1]+im[k-1]*im[k-1]&&p>re[k+1]*re[k+1]+im[k+1]*im[k+1]){int note=AudioEngine.midi(f);chroma[Math.floorMod(note,12)]+=Math.sqrt(p);}
            }
            flat+=Math.exp(log/(n/2-1))/Math.max(1e-12,mean/(n/2-1));frames++;
        }
        r.lowRatio=lo/Math.max(total,1e-12);r.midRatio=mi/Math.max(total,1e-12);r.highRatio=hi/Math.max(total,1e-12);r.centroid=cent/Math.max(total,1e-12);r.flatness=flat/Math.max(frames,1);
        double[] maj={6.35,2.23,3.48,2.33,4.38,4.09,2.52,5.19,2.39,3.66,2.29,2.88},min={6.33,2.68,3.52,5.38,2.60,3.53,2.54,4.75,3.98,2.69,3.34,3.17};double best=-1e20,second=-1e20;
        double avg=Arrays.stream(chroma).average().orElse(0);
        for(int root=0;root<12;root++)for(int mode=0;mode<2;mode++){double[] profile=mode==0?maj:min;double pm=Arrays.stream(profile).average().orElse(0),dot=0,x=0,y=0;for(int k=0;k<12;k++){double c=chroma[(root+k)%12]-avg,p=profile[k]-pm;dot+=c*p;x+=c*c;y+=p*p;}double score=dot/Math.sqrt(x*y+1e-12);
            if(score>best){second=best;best=score;r.root=root;r.minor=mode==1;}else second=Math.max(second,score);}
        r.keyConfidence=Math.max(0,best-second);return r;
    }
}
