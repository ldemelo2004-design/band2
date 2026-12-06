package br.band2.studio;
import java.util.*;
final class PresetLab {
    static String suggest(AudioEngine.Analysis a,MusicFeatures.Result f){
        double bpm=a.bpm>0?a.bpm:120;
        if(f!=null&&f.lowRatio>.58&&bpm>=125)return "Funk";
        if(bpm>=125)return "Emo Trap";
        if(bpm<=100)return "R&B";
        return "Pop";
    }
    static List<AudioEngine.Preset> create(AudioEngine.Analysis a,MusicFeatures.Result f,String genre,double bpm,int count){
        String[] names={"Lead definido","Melódico íntimo","Atmosfera ampla","Presença rítmica","Voz seca","Cor quente","Eco musical","Refrão suave","Impacto","Camada distante"};
        double[] ratios={2.5,2,2.8,3.6,2.2,2.7,2.4,1.8,4.1,2.5},drives={1,1.06,1.04,1.16,1,1.28,1.05,.95,1.45,1.08},rooms={.07,.14,.28,.06,.02,.1,.11,.2,.05,.32},echo={.03,.06,.14,.04,.01,.04,.23,.09,.04,.18};
        double low=f==null?.3:f.lowRatio,mid=f==null?.5:f.midRatio,high=f==null?.2:f.highRatio;
        List<AudioEngine.Preset> out=new ArrayList<>();for(int i=0;i<Math.min(10,Math.max(1,count));i++){
            double hp=65+low*95+i%3*9, ratio=ratios[i]+Math.max(0,mid-.5)*.8, room=rooms[i]*(1-mid*.42),delay=echo[i]*(1-mid*.3);
            double drive=drives[i]*(1-high*.12);if(genre.equals("Funk")){room*=.65;drive*=1.08;}
            double ms=60000/Math.max(60,bpm)*(i%3==0?.5:i%3==1?.75:1);
            out.add(StudioDSP.valid(names[i],new double[]{hp,-18,ratio,drive,delay,room,ms}));
        }return out;
    }
    static String explain(AudioEngine.Preset p,AudioEngine.Analysis a,MusicFeatures.Result f){
        String key=f!=null&&f.keyConfidence>.04?f.key():a.notes.isEmpty()?"indeterminada":a.key();
        return String.format(Locale.US,"%s\nBandLab Free — guia aproximado\nTonalidade candidata: %s\n\n01 · Filtro passa-altas %.0f Hz\nReduz graves desnecessários na voz e abre espaço para o baixo.\n02 · Compressor %.1f:1 / %.1f dBFS\nControla picos; limiar provisório sem vocal.\n03 · Saturação %.2f\nAdiciona caráter harmônico.\n04 · Delay %.0f ms / %.0f%%\nEco sincronizado com o tempo escolhido.\n05 · Ambiência %.0f%%\nProfundidade ajustada à densidade do beat.\n",p.name,key,p.highPass,p.ratio,p.threshold,p.drive,p.delayMs,p.delayMix*100,p.reverbMix*100);
    }
}
