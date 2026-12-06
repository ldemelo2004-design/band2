package br.band2.studio;

import android.Manifest;
import android.app.Activity;
import android.os.Bundle;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.*;
import android.net.Uri;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

public final class MainActivity extends Activity {
    static final int IMPORT=10, EXPORT=11, MIC=12;
    static final int BG=0xff101015, PANEL=0xff211e2b, ACCENT=0xffa78bfa, MUTED=0xffb5b0c1;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    LinearLayout body, options; TextView status, report, recordingLabel, presetReport;
    Spinner styles; SeekBar count,tempo; TextView countLabel,tempoLabel;
    Button record, importButton, generate, analyze, export, playDry, playBeat, playWet, playMix;
    ProgressBar progress;
    MediaRecorder recorder; MediaPlayer player; File recording;
    volatile boolean busy=false; boolean recordingNow=false;
    float[] source,beat,wet,mix; AudioEngine.Analysis analysis;
    AudioEngine.Preset selectedPreset; int variants=1,selected=0; double bpm=120; String style="Emo Trap";
    File lastSource; int beatId=-1;
    @Override public void onCreate(Bundle b){
        super.onCreate(b);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);build();
        File f=new File(getFilesDir(),"latest.wav");if(f.isFile()) load(Uri.fromFile(f),false);
    }
    int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    GradientDrawable bg(int c,int r){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(r));return d;}
    TextView txt(String s,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    void add(LinearLayout parent,View v,int margin){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(margin);parent.addView(v,p);}
    Button btn(String s,Runnable action){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextSize(15);b.setTextColor(Color.WHITE);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff453469));b.setMinHeight(dp(48));b.setOnClickListener(v->action.run());return b;}
    LinearLayout panel(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);l.setPadding(dp(16),dp(16),dp(16),dp(16));l.setBackground(bg(PANEL,18));return l;}
    void heading(LinearLayout p,String s){add(p,txt(s,19,Color.WHITE,true),0);}
    void build(){
        ScrollView sc=new ScrollView(this);sc.setFillViewport(true);sc.setBackgroundColor(BG);
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(18),dp(14),dp(18),dp(30));sc.addView(body);setContentView(sc);
        add(body,txt("BAND2",32,ACCENT,true),0);add(body,txt("GENESIS STUDIO  /  OFFLINE",11,MUTED,true),2);
        add(body,txt("Transforme sua ideia em música",24,Color.WHITE,true),18);
        add(body,txt("Grave ou importe uma voz, cantarolado ou beat. Crie uma produção original no aparelho.",14,MUTED,false),5);
        LinearLayout p=panel();heading(p,"1  •  Sua gravação");
        recordingLabel=txt("Nenhum áudio selecionado",14,MUTED,false);add(p,recordingLabel,8);
        record=btn("Gravar minha ideia",this::toggleRecord);add(p,record,8);
        importButton=btn("Importar áudio",()->{if(busy||recordingNow)return;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,IMPORT);});add(p,importButton,4);
        add(body,p,14);
        p=panel();heading(p,"2  •  Análise musical");report=txt("BPM e tonalidade serão estimados a partir do sinal. Resultados de áudio polifônico podem ser imprecisos.",14,MUTED,false);add(p,report,8);
        analyze=btn("Reanalisar áudio",()->{if(source!=null&&!busy)runAnalysis(source);});add(p,analyze,7);add(body,p,12);
        p=panel();heading(p,"3  •  Criar produção");
        add(p,txt("Estilo musical",13,MUTED,false),9);styles=new Spinner(this);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Emo Trap","Funk","Drill","R&B","Pop","Boombap"});
        styles.setAdapter(adapter);add(p,styles,3);
        tempoLabel=txt("Tempo: 120 BPM (ajustável)",14,Color.WHITE,false);add(p,tempoLabel,12);
        tempo=new SeekBar(this);tempo.setMax(140);tempo.setProgress(60);add(p,tempo,0);
        tempo.setOnSeekBarChangeListener(listener(()->tempoLabel.setText("Tempo: "+(60+tempo.getProgress())+" BPM (ajustável)")));
        countLabel=txt("Quantidade de variações: 3",14,Color.WHITE,false);add(p,countLabel,7);
        count=new SeekBar(this);count.setMax(9);count.setProgress(2);add(p,count,0);
        count.setOnSeekBarChangeListener(listener(()->countLabel.setText("Quantidade de variações: "+(count.getProgress()+1))));
        generate=btn("Criar beat e preset",this::generate);add(p,generate,12);
        options=new LinearLayout(this);options.setOrientation(LinearLayout.VERTICAL);add(p,options,4);add(body,p,12);
        p=panel();heading(p,"4  •  Escutar e comparar");
        playDry=btn("Voz / áudio original",()->play(source,"original"));add(p,playDry,8);
        playBeat=btn("Beat gerado",()->play(beat,"beat"));add(p,playBeat,3);
        playWet=btn("Áudio com efeitos",()->play(wet,"vocal"));add(p,playWet,3);
        playMix=btn("Beat + voz tratada",()->play(mix,"mix"));add(p,playMix,3);
        add(p,btn("Parar reprodução",this::stopPlayer),3);
        presetReport=txt("O preset aparecerá após a geração.",14,MUTED,false);add(p,presetReport,12);
        export=btn("Exportar ZIP para produção / BandLab",this::export);add(p,export,12);add(body,p,12);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleSmall);progress.setVisibility(View.GONE);add(body,progress,12);
        status=txt("Pronto • processamento local • sem conta",13,MUTED,false);add(body,status,8);
        updateButtons();
    }
    SeekBar.OnSeekBarChangeListener listener(Runnable r){return new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int p,boolean u){r.run();}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}};}
    void updateButtons(){
        boolean ok=!busy&&!recordingNow;importButton.setEnabled(ok);record.setEnabled(!busy);
        analyze.setEnabled(ok&&source!=null);generate.setEnabled(ok&&analysis!=null);
        playDry.setEnabled(ok&&source!=null);playBeat.setEnabled(ok&&beat!=null);playWet.setEnabled(ok&&wet!=null);playMix.setEnabled(ok&&mix!=null);export.setEnabled(ok&&mix!=null);
        for(int i=0;i<options.getChildCount();i++)options.getChildAt(i).setEnabled(ok);
    }
    void state(boolean b,String s){busy=b;progress.setVisibility(b?View.VISIBLE:View.GONE);status.setText(s);updateButtons();}
    interface Job {void run()throws Exception;}
    void task(String label,Job j){
        if(busy||recordingNow)return;stopPlayer();state(true,label);
        worker.execute(()->{try{j.run();}catch(Exception e){runOnUiThread(()->state(false,"Erro: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage())));}});
    }
    void toggleRecord(){
        if(recordingNow){
            try{recorder.stop();}catch(RuntimeException e){releaseRecorder();recordingNow=false;record.setText("Gravar minha ideia");state(false,"Gravação curta ou interrompida. Tente novamente.");return;}
            releaseRecorder();recordingNow=false;record.setText("Gravar minha ideia");updateButtons();load(Uri.fromFile(recording),true);return;
        }
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},MIC);return;}
        try{
            stopPlayer();recording=File.createTempFile("take-",".m4a",getFilesDir());recorder=new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);recorder.setAudioSamplingRate(44100);recorder.setAudioEncodingBitRate(128000);
            recorder.setOutputFile(recording.getAbsolutePath());recorder.setMaxDuration(AudioEngine.MAX_SECONDS*1000);
            recorder.setOnInfoListener((r,w,e)->{if(w==MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED&&recordingNow)toggleRecord();});
            recorder.prepare();recorder.start();recordingNow=true;record.setText("Parar gravação");status.setText("Gravando…");updateButtons();
        }catch(Exception e){releaseRecorder();state(false,"Não foi possível gravar: "+e.getMessage());}
    }
    void releaseRecorder(){if(recorder!=null){try{recorder.release();}catch(Exception ignored){}recorder=null;}}
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] g){super.onRequestPermissionsResult(req,p,g);if(req==MIC&&g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED)toggleRecord();}
    void load(Uri uri,boolean persist){
        task("Decodificando e analisando áudio…",()->{
            float[] audio=AudioIO.decode(this,uri);
            AudioEngine.Analysis a=AudioEngine.analyze(audio);
            if(persist){File dest=new File(getFilesDir(),"latest.wav");File temp=new File(getFilesDir(),"latest.tmp");try(OutputStream o=new BufferedOutputStream(new FileOutputStream(temp))){AudioEngine.wav(o,audio);}if(!temp.renameTo(dest))throw new IOException("Não foi possível salvar o áudio.");}
            runOnUiThread(()->setSource(audio,a));
        });
    }
    void runAnalysis(float[] a){task("Analisando…",()->{AudioEngine.Analysis result=AudioEngine.analyze(a);runOnUiThread(()->setSource(a,result));});}
    void setSource(float[] a,AudioEngine.Analysis r){
        source=a;analysis=r;beat=wet=mix=null;selectedPreset=null;options.removeAllViews();
        recordingLabel.setText(String.format(Locale.US,"Áudio carregado • %.1f s • mono 22,05 kHz",a.length/(double)AudioEngine.SR));
        String key=r.notes.isEmpty()?"Indeterminada":r.key()+(r.keyConfidence<.12?" (baixa confiança)":" (estimativa)");
        String t=r.bpm>0?String.format(Locale.US,"%.1f BPM (confiança %.2f)",r.bpm,r.tempoConfidence):"Indeterminado — escolha um BPM";
        report.setText("Tempo: "+t+"\nTonalidade: "+key+"\nNotas monofônicas detectadas: "+r.notes.size()+"\nPico: "+String.format(Locale.US,"%.1f dBFS",20*Math.log10(Math.max(.00001,r.peak)))+"\nUse o seletor de estilo; esta versão não classifica gêneros automaticamente.");
        if(r.bpm>0)tempo.setProgress((int)AudioEngine.clip(Math.round(r.bpm)-60,0,140));
        presetReport.setText("Gere uma produção para obter os parâmetros.");state(false,"Análise concluída.");
    }
    void generate(){
        if(analysis==null||busy)return;
        variants=count.getProgress()+1;style=String.valueOf(styles.getSelectedItem());bpm=60+tempo.getProgress();
        options.removeAllViews();
        for(int i=0;i<variants;i++){final int index=i;add(options,btn("Versão "+(i+1)+" • gerar / escutar",()->render(index)),2);}
        render(0);
    }
    void render(int index){
        if(source==null||busy)return;final float[] s=source;final AudioEngine.Analysis a=analysis;final String genre=style;final double tempoValue=bpm;
        task("Sintetizando instrumental e aplicando efeitos…",()->{
            float[] b=AudioEngine.beat(s,a,genre,index,tempoValue);AudioEngine.Preset p=AudioEngine.preset(a,genre,index);
            float[] w=AudioEngine.process(s,p),m=AudioEngine.mix(w,b);
            runOnUiThread(()->{beat=b;wet=w;mix=m;selectedPreset=p;selected=index;presetReport.setText("Versão "+(index+1)+"\n"+p.guide());state(false,"Versão "+(index+1)+" pronta. Compare as faixas.");});
        });
    }
    void stopPlayer(){if(player!=null){try{player.release();}catch(Exception ignored){}player=null;}}
    void play(float[] data,String label){
        if(data==null||busy||recordingNow)return;
        task("Preparando reprodução…",()->{
            File f=AudioIO.write(this,"preview",data);
            runOnUiThread(()->{try{player=new MediaPlayer();player.setDataSource(f.getAbsolutePath());player.prepare();player.setOnCompletionListener(p->{stopPlayer();status.setText("Reprodução concluída.");});player.start();state(false,"Reproduzindo "+label);}catch(Exception e){stopPlayer();state(false,"Erro de reprodução: "+e.getMessage());}});
        });
    }
    void export(){if(mix==null||busy)return;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE,"BAND2-producao.zip");startActivityForResult(i,EXPORT);}
    void writeExport(Uri uri){
        if(mix==null)return;final float[] s=source,b=beat,w=wet,m=mix;final AudioEngine.Preset p=selectedPreset;final double t=bpm;final String genre=style;
        task("Exportando faixas alinhadas…",()->{
            OutputStream stream=getContentResolver().openOutputStream(uri,"w");if(stream==null)throw new IOException("Destino indisponível.");
            try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(stream))){
                putWav(zip,"01-original-mono.wav",s);putWav(zip,"02-instrumental.wav",b);putWav(zip,"03-vocal-processado.wav",w);putWav(zip,"04-mix.wav",m);
                zip.putNextEntry(new ZipEntry("LEIA-ME.txt"));zip.write(("BAND2\nEstilo: "+genre+"\nBPM escolhido: "+t+"\nTodos os WAV começam em zero e usam 22050 Hz mono. Importe as faixas separadamente no seu DAW.\n\n"+p.guide()).getBytes(java.nio.charset.StandardCharsets.UTF_8));zip.closeEntry();
            }
            runOnUiThread(()->state(false,"ZIP exportado com sucesso."));
        });
    }
    static void putWav(ZipOutputStream z,String name,float[] data)throws IOException{z.putNextEntry(new ZipEntry(name));AudioEngine.wav(z,data);z.closeEntry();}
    @Override protected void onActivityResult(int req,int res,Intent d){super.onActivityResult(req,res,d);if(res!=RESULT_OK||d==null||d.getData()==null)return;if(req==IMPORT)load(d.getData(),true);if(req==EXPORT)writeExport(d.getData());}
    @Override protected void onDestroy(){stopPlayer();releaseRecorder();worker.shutdownNow();super.onDestroy();}
}
