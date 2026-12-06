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
    static final int IMPORT=10, EXPORT=11, MIC=12, BACKING=13, REFERENCE=14, MODEL=15;
    static final int BG=0xff101015, PANEL=0xff211e2b, ACCENT=0xffa78bfa, MUTED=0xffb5b0c1;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    LinearLayout body, options; TextView status, report, recordingLabel, presetReport;
    Spinner styles; SeekBar count,tempo; TextView countLabel,tempoLabel;
    Button record, importButton, generate, analyze, export, playDry, playBeat, playWet, playMix;
    ProgressBar progress;
    MediaRecorder recorder; MediaPlayer player; File recording;
    volatile boolean busy=false; boolean recordingNow=false;
    float[] source,beat,wet,mix,backing,reference,mastered; AudioEngine.Analysis analysis;
    AudioEngine.Preset selectedPreset,previousPreset; int variants=1,selected=0; double bpm=120; String style="Emo Trap";
    File lastSource; int beatId=-1; SeekBar tuning,voiceGain,beatGain; CheckBox useMaster,beatOnly; WaveformView waveform; MusicFeatures.Result features; AudioEngine.Instrumental stems; EditText instruction; Button editPreset,saveProject,loadProject,aiImprove; double tuneStrength=.45;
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
        waveform=new WaveformView(this);p.addView(waveform,new LinearLayout.LayoutParams(-1,dp(72)));
        beatOnly=new CheckBox(this);beatOnly.setText("Meu áudio é um beat (gerar apenas presets)");beatOnly.setTextColor(Color.WHITE);add(p,beatOnly,4);
        beatOnly.setChecked(getPreferences(0).getBoolean("beatOnly",false));beatOnly.setOnCheckedChangeListener((v,checked)->{getPreferences(0).edit().putBoolean("beatOnly",checked).apply();if(!busy){stems=null;beat=wet=mix=mastered=null;selectedPreset=previousPreset=null;options.removeAllViews();presetReport.setText("Gere novas opções para este modo.");updateButtons();}});
        record=btn("Gravar minha ideia",this::toggleRecord);add(p,record,8);
        importButton=btn("Importar áudio",()->{if(busy||recordingNow)return;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,IMPORT);});add(p,importButton,4);
        add(p,btn("Importar instrumental separado",()->pick(BACKING)),4);
        add(p,btn("Importar referência vocal",()->pick(REFERENCE)),4);
        add(p,btn("Remover instrumental e referência",()->{if(!busy){backing=reference=null;status.setText("Referências removidas.");}}),4);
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
        tuning=slider(p,"Correção vocal (nativa)",45);voiceGain=slider(p,"Volume vocal",85);beatGain=slider(p,"Volume instrumental",65);
        useMaster=new CheckBox(this);useMaster.setText("Masterização básica");useMaster.setTextColor(Color.WHITE);useMaster.setChecked(true);add(p,useMaster,4);
        generate=btn("Criar beat e preset",this::generate);add(p,generate,12);
        options=new LinearLayout(this);options.setOrientation(LinearLayout.VERTICAL);add(p,options,4);add(body,p,12);
        p=panel();heading(p,"4  •  Escutar e comparar");
        playDry=btn("Voz / áudio original",()->play(source,"original"));add(p,playDry,8);
        playBeat=btn("Beat gerado",()->play(beat,"beat"));add(p,playBeat,3);
        playWet=btn("Áudio com efeitos",()->play(wet,"vocal"));add(p,playWet,3);
        playMix=btn("Beat + voz tratada",()->play(mix,"mix"));add(p,playMix,3);
        add(p,btn("Parar reprodução",this::stopPlayer),3);
        presetReport=txt("O preset aparecerá após a geração.",14,MUTED,false);add(p,presetReport,12);
        editPreset=btn("Editar parâmetros do preset",this::editPreset);add(p,editPreset,5);
        add(p,btn("Otimizar pelo sinal de áudio",this::optimize),4);
        add(p,btn("Desfazer última alteração do preset",()->{if(previousPreset!=null&&!busy){AudioEngine.Preset p0=previousPreset;applyPreset(p0);}}),4);
        add(p,btn("Escutar master",()->play(mastered,"master")),4);
        add(p,btn("Escutar bateria",()->{if(stems!=null)play(stems.drums,"bateria");else status.setText("Disponível para instrumentais gerados.");}),3);
        add(p,btn("Escutar baixo",()->{if(stems!=null)play(stems.bass,"baixo");else status.setText("Disponível para instrumentais gerados.");}),3);
        add(p,btn("Escutar harmonia",()->{if(stems!=null)play(stems.harmony,"harmonia");else status.setText("Disponível para instrumentais gerados.");}),3);
        add(p,btn("Escutar melodia",()->{if(stems!=null)play(stems.melody,"melodia");else status.setText("Disponível para instrumentais gerados.");}),3);
        instruction=new EditText(this);instruction.setHint("Ex.: mais seco, mais quente, menos eco");instruction.setTextColor(Color.WHITE);instruction.setHintTextColor(MUTED);add(p,instruction,4);
        add(p,btn("Aplicar comando (regras locais)",this::applyInstruction),4);
        add(p,btn("Instalar modelo GGUF local",()->pick(MODEL)),4);
        aiImprove=btn("Revisar com IA local",this::aiReview);add(p,aiImprove,4);
        add(p,btn("Salvar projeto local",this::saveProject),4);add(p,btn("Abrir projeto salvo",this::openProject),4);
        export=btn("Exportar ZIP para produção / BandLab",this::export);add(p,export,12);add(body,p,12);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleSmall);progress.setVisibility(View.GONE);add(body,progress,12);
        status=txt("Pronto • processamento local • sem conta",13,MUTED,false);add(body,status,8);
        updateButtons();
    }
    SeekBar.OnSeekBarChangeListener listener(Runnable r){return new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int p,boolean u){r.run();}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}};}
    void updateButtons(){
        boolean ok=!busy&&!recordingNow;importButton.setEnabled(ok);record.setEnabled(!busy);
        analyze.setEnabled(ok&&source!=null);generate.setEnabled(ok&&analysis!=null);
        playDry.setEnabled(ok&&source!=null);playBeat.setEnabled(ok&&beat!=null);playWet.setEnabled(ok&&wet!=null);playMix.setEnabled(ok&&mix!=null);export.setEnabled(ok&&selectedPreset!=null);beatOnly.setEnabled(ok);editPreset.setEnabled(ok&&selectedPreset!=null);aiImprove.setEnabled(ok&&selectedPreset!=null);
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
        beatOnly.setChecked(false);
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
            AudioEngine.Analysis a=AudioEngine.analyze(audio);MusicFeatures.Result f=MusicFeatures.analyze(audio);
            if(persist){File dest=new File(getFilesDir(),"latest.wav");File temp=new File(getFilesDir(),"latest.tmp");try(OutputStream o=new BufferedOutputStream(new FileOutputStream(temp))){AudioEngine.wav(o,audio);}if(!temp.renameTo(dest))throw new IOException("Não foi possível salvar o áudio.");}
            runOnUiThread(()->{features=f;setSource(audio,a);});
        });
    }
    void runAnalysis(float[] a){task("Analisando…",()->{AudioEngine.Analysis result=AudioEngine.analyze(a);MusicFeatures.Result f=MusicFeatures.analyze(a);runOnUiThread(()->{features=f;setSource(a,result);});});}
    void setSource(float[] a,AudioEngine.Analysis r){
        source=a;analysis=r;waveform.setAudio(a);beat=wet=mix=mastered=null;selectedPreset=previousPreset=null;options.removeAllViews();
        recordingLabel.setText(String.format(Locale.US,"Áudio carregado • %.1f s • mono 22,05 kHz",a.length/(double)AudioEngine.SR));
        String key=r.notes.isEmpty()?"Indeterminada":r.key()+(r.keyConfidence<.12?" (baixa confiança)":" (estimativa)");
        String t=r.bpm>0?String.format(Locale.US,"%.1f BPM (confiança %.2f)",r.bpm,r.tempoConfidence):"Indeterminado — escolha um BPM";
        report.setText("Tempo: "+t+"\nTonalidade: "+key+"\nNotas monofônicas detectadas: "+r.notes.size()+"\nPico: "+String.format(Locale.US,"%.1f dBFS",20*Math.log10(Math.max(.00001,r.peak)))+(features==null?"":"\n"+features.summary())+"\nEstilos são sugestões criativas, não classificação neural.");
        if(beatOnly.isChecked()&&features!=null&&features.keyConfidence>.05){report.append("\nTonalidade espectral candidata: "+features.key());}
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
        if(source==null||busy)return;
        if(beatOnly.isChecked()){
            AudioEngine.Preset p=AudioEngine.preset(analysis,style,index);double[] v=StudioDSP.values(p);
            v[1]=-18;v[6]=30000/bpm;if(features!=null){v[0]=AudioEngine.clip(70+features.lowRatio*90,65,160);v[5]*=1-features.midRatio*.45;}
            selectedPreset=StudioDSP.valid(p.name+" • sugestão para beat",v);selected=index;beat=source;wet=mix=mastered=null;
            presetReport.setText(selectedPreset.guide()+"\n"+StudioDSP.bandlab(selectedPreset,analysis)+"\nSem vocal: parâmetros de compressão são pontos de partida. Importe voz separada para avaliação audível.");
            state(false,"Preset sugerido sem processar o instrumental.");return;
        }
        final float[] s=source;final AudioEngine.Analysis a=analysis;final String genre=style;final double tempoValue=bpm;final float[] ext=backing,ref=reference;final double strength=tuning.getProgress()/100.0,vg=voiceGain.getProgress()/100.0,bg=beatGain.getProgress()/100.0;final boolean master=useMaster.isChecked();
        task("Sintetizando instrumental e aplicando efeitos…",()->{
            AudioEngine.Instrumental parts=ext==null?AudioEngine.instrumental(s,a,genre,index,tempoValue):null;
            float[] b=parts==null?Arrays.copyOf(ext,Math.max(ext.length,s.length)):parts.mix;AudioEngine.Preset p=AudioEngine.preset(a,genre,index);
            p=StudioDSP.withTempo(p,tempoValue);if(ref!=null)p=StudioDSP.match(s,ref,p);final AudioEngine.Preset chosen=p;
            float[] w=AudioEngine.process(StudioDSP.tune(s,a,strength),p),m=StudioDSP.mix(w,b,vg,bg);float[] finalMaster=master?StudioDSP.master(m):m;
            runOnUiThread(()->{stems=parts;beat=b;wet=w;mix=m;mastered=finalMaster;selectedPreset=chosen;selected=index;presetReport.setText("Versão "+(index+1)+"\n"+chosen.guide()+"\n"+StudioDSP.bandlab(chosen,a));state(false,"Versão "+(index+1)+" pronta. Compare as faixas.");});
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
    void export(){if(selectedPreset==null||busy)return;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE,"BAND2-producao.zip");startActivityForResult(i,EXPORT);}
    void writeExport(Uri uri){
        if(selectedPreset==null)return;final float[] s=source,b=beat,w=wet,m=mix,ms=mastered;final AudioEngine.Preset p=selectedPreset;final AudioEngine.Instrumental parts=stems;final double t=bpm;final String genre=style;
        task("Exportando faixas alinhadas…",()->{
            OutputStream stream=getContentResolver().openOutputStream(uri,"w");if(stream==null)throw new IOException("Destino indisponível.");
            try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(stream))){
                if(m!=null){putWav(zip,"01-original-mono.wav",s);putWav(zip,"02-instrumental.wav",b);putWav(zip,"03-vocal-processado.wav",w);putWav(zip,"04-mix.wav",m);if(ms!=null)putWav(zip,"05-master.wav",ms);if(parts!=null){putWav(zip,"stems/01-bateria.wav",parts.drums);putWav(zip,"stems/02-baixo.wav",parts.bass);putWav(zip,"stems/03-harmonia.wav",parts.harmony);putWav(zip,"stems/04-melodia.wav",parts.melody);}
                zip.putNextEntry(new ZipEntry("melodia.mid"));StudioDSP.midi(zip,analysis,t);zip.closeEntry();}
                zip.putNextEntry(new ZipEntry("preset.band2preset"));zip.write(StudioDSP.json(p).getBytes(java.nio.charset.StandardCharsets.UTF_8));zip.closeEntry();
                zip.putNextEntry(new ZipEntry("LEIA-ME.txt"));zip.write(("BAND2\nEstilo: "+genre+"\nBPM escolhido: "+t+"\nTodos os WAV começam em zero e usam 22050 Hz mono. Importe as faixas separadamente no seu DAW.\n\n"+p.guide()+"\n"+StudioDSP.bandlab(p,analysis)).getBytes(java.nio.charset.StandardCharsets.UTF_8));zip.closeEntry();
            }
            runOnUiThread(()->state(false,"ZIP exportado com sucesso."));
        });
    }
    static void putWav(ZipOutputStream z,String name,float[] data)throws IOException{z.putNextEntry(new ZipEntry(name));AudioEngine.wav(z,data);z.closeEntry();}
    @Override protected void onActivityResult(int req,int res,Intent d){super.onActivityResult(req,res,d);if(res!=RESULT_OK||d==null||d.getData()==null)return;if(req==IMPORT)load(d.getData(),true);if(req==EXPORT)writeExport(d.getData());if(req==BACKING||req==REFERENCE){final Uri u=d.getData();task("Analisando faixa adicional…",()->{float[] x=AudioIO.decode(this,u);runOnUiThread(()->{if(req==BACKING)backing=x;else reference=x;state(false,req==BACKING?"Instrumental importado. Gere novamente.":"Referência importada. Gere novamente.");});});}if(req==MODEL){final Uri u=d.getData();task("Importando modelo local…",()->{LocalAI.install(this,u);runOnUiThread(()->state(false,"Modelo importado. Use Revisar com IA local."));});}}
    SeekBar slider(LinearLayout p,String title,int value){TextView l=txt(title+": "+value+"%",13,MUTED,false);add(p,l,8);SeekBar s=new SeekBar(this);s.setMax(100);s.setProgress(value);s.setOnSeekBarChangeListener(listener(()->l.setText(title+": "+s.getProgress()+"%")));add(p,s,0);return s;}
    void pick(int code){if(busy||recordingNow)return;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(code==MODEL?"*/*":"audio/*").addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,code);}
    void applyPreset(AudioEngine.Preset p){
        if(source==null||beat==null||busy||recordingNow)return;
        if(beatOnly.isChecked()){previousPreset=selectedPreset;selectedPreset=p;presetReport.setText(p.guide()+"\n"+StudioDSP.bandlab(p,analysis)+"\nSugestão sem vocal de teste.");state(false,"Preset atualizado.");return;}
        final float[] s=source,b=beat;final AudioEngine.Analysis a=analysis;final double strength=tuning.getProgress()/100.0,vg=voiceGain.getProgress()/100.0,bg=beatGain.getProgress()/100.0;final boolean master=useMaster.isChecked();
        task("Renderizando preset atualizado…",()->{float[] w=AudioEngine.process(StudioDSP.tune(s,a,strength),p),m=StudioDSP.mix(w,b,vg,bg),ms=master?StudioDSP.master(m):m;
            runOnUiThread(()->{previousPreset=selectedPreset;selectedPreset=p;wet=w;mix=m;mastered=ms;presetReport.setText(p.guide()+"\n"+StudioDSP.bandlab(p,a));state(false,"Preset atualizado.");});});
    }
    void editPreset(){
        if(selectedPreset==null||busy||recordingNow)return;AudioEngine.Preset old=selectedPreset;LinearLayout p=panel();
        String[] labels={"Filtro Hz","Limiar dBFS","Ratio","Saturação","Mix delay 0–1","Mix reverb 0–1","Delay ms"};
        double[] values={old.highPass,old.threshold,old.ratio,old.drive,old.delayMix,old.reverbMix,old.delayMs};EditText[] fields=new EditText[7];
        for(int i=0;i<7;i++){add(p,txt(labels[i],13,MUTED,false),3);fields[i]=new EditText(this);fields[i].setInputType(8194|4096);fields[i].setText(String.format(Locale.US,"%.3f",values[i]));add(p,fields[i],0);}
        ScrollView scroll=new ScrollView(this);scroll.addView(p);
        new android.app.AlertDialog.Builder(this).setTitle("Editar preset").setView(scroll).setNegativeButton("Cancelar",null).setPositiveButton("Aplicar",(d,w)->{try{double[] v=new double[7];for(int i=0;i<7;i++)v[i]=Double.parseDouble(fields[i].getText().toString().replace(',','.'));applyPreset(StudioDSP.valid(old.name,v));}catch(Exception e){status.setText("Parâmetros inválidos.");}}).show();
    }
    void optimize(){if(selectedPreset==null||busy||recordingNow)return;if(beatOnly.isChecked()){status.setText("A otimização medida precisa de uma gravação vocal.");return;}final AudioEngine.Preset p=selectedPreset;final float[] s=source;task("Avaliando dinâmica e brilho…",()->{AudioEngine.Preset revised=StudioDSP.optimize(s,p);runOnUiThread(()->{state(false,"Análise concluída.");applyPreset(revised);});});}
    void applyInstruction(){if(selectedPreset==null||busy||recordingNow)return;String cmd=instruction.getText().toString();AudioEngine.Preset p=StudioDSP.command(selectedPreset,cmd);if(p==selectedPreset){status.setText("Comando não reconhecido pelas regras locais. Use a IA com modelo instalado ou edite o preset.");return;}applyPreset(p);}
    void aiReview(){
        if(selectedPreset==null||busy||recordingNow)return;final AudioEngine.Preset old=selectedPreset;final String cmd=instruction.getText().toString();
        final AudioEngine.Analysis a=analysis;final boolean instrumentalOnly=beatOnly.isChecked();
        task("Executando IA local (GGUF)…",()->{AudioEngine.Preset p=LocalAI.review(this,old,a,cmd,instrumentalOnly);runOnUiThread(()->{state(false,"Proposta validada.");applyPreset(p);});});
    }
    void saveProject(){
        if(selectedPreset==null||busy||recordingNow)return;
        if(beatOnly.isChecked()){status.setText("Exporte o preset pelo botão ZIP.");return;}
        final float[] s=source,b=beat;final AudioEngine.Preset p=selectedPreset;final double t=bpm;final String genre=style;
        task("Salvando projeto…",()->{File f=new File(getFilesDir(),"project");if(!f.isDirectory()&&!f.mkdirs())throw new IOException("Diretório indisponível.");
            StudioDSP.save(f,s,b,p,t,genre);runOnUiThread(()->state(false,"Projeto salvo localmente."));});
    }
    void openProject(){
        if(busy||recordingNow)return;task("Abrindo projeto…",()->{File f=new File(getFilesDir(),"project");StudioDSP.Project p=StudioDSP.open(f);AudioEngine.Analysis a=AudioEngine.analyze(p.source);
            runOnUiThread(()->{beatOnly.setChecked(false);features=null;setSource(p.source,a);beat=p.beat;backing=null;reference=null;bpm=p.bpm;style=p.genre;tempo.setProgress((int)bpm-60);applyPreset(p.preset);});});
    }
    @Override protected void onDestroy(){stopPlayer();releaseRecorder();worker.shutdownNow();super.onDestroy();}
}
