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
    static final int IMPORT=10, EXPORT=11, MIC=12, BACKING=13, REFERENCE=14, MODEL=15, ZERO_BLEED=16, DIAGNOSTIC=17;
    static final int BG=0xff121418, PANEL=0xff1b1e24, ACCENT=0xffd9e3ff, MUTED=0xffa3a9b5;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    LinearLayout body, options; TextView status, report, recordingLabel, presetReport;
    Spinner styles; SeekBar count,tempo; TextView countLabel,tempoLabel;
    Button record, importButton, generate, analyze, export, playDry, playBeat, playWet, playMix;
    ProgressBar progress;
    MediaRecorder recorder; MediaPlayer player; File recording;
    volatile boolean busy=false; boolean recordingNow=false;
    float[] source,beat,wet,mix,backing,reference,mastered; AudioEngine.Analysis analysis;
    AudioEngine.Preset selectedPreset,previousPreset; int variants=1,selected=0; double bpm=120; String style="Emo Trap";
    File lastSource; int beatId=-1; SeekBar tuning,voiceGain,beatGain; CheckBox useMaster,beatOnly; WaveformView waveform; MusicFeatures.Result features; AudioEngine.Instrumental stems; EditText instruction; Button editPreset,saveProject,loadProject,aiImprove; double tuneStrength=.45; LinearLayout[] pages=new LinearLayout[5]; Button[] nav=new Button[5]; LinearLayout workspace,assetPanel,analysisPanel,createPanel,resultPanel,productionPanel,studioExtras; TextView pageTitle,chatLog,modelStatus; Button sendChat,zeroBleed; volatile boolean destroyed=false; volatile boolean aiRunning=false; boolean preparingPlayback=false; int playbackEpoch=0; String liveReply=""; File originalBeatFile; int currentPage=0; boolean referenceMode=false, pendingBeat=false; ArrayList<String> history=new ArrayList<>(); ArrayList<AudioEngine.Preset> candidates=new ArrayList<>(); float[] previewVoice;
    @Override public void onCreate(Bundle b){
        super.onCreate(b);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);build();
        File f=new File(getFilesDir(),"latest.wav");if(f.isFile()){File original=new File(getFilesDir(),"latest-original-beat");if(beatOnly.isChecked()&&original.isFile())originalBeatFile=original;load(Uri.fromFile(f),false);}
    }
    int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    GradientDrawable bg(int c,int r){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(r));return d;}
    TextView txt(String s,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    void add(LinearLayout parent,View v,int margin){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(margin);parent.addView(v,p);}
    Button btn(String s,Runnable action){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextSize(15);b.setTextColor(0xffe8eaf0);b.setBackground(bg(0xff262a34,12));b.setPadding(dp(12),dp(10),dp(12),dp(10));b.setMinHeight(dp(46));b.setOnClickListener(v->action.run());return b;}
    LinearLayout panel(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);l.setPadding(dp(16),dp(16),dp(16),dp(16));l.setBackground(bg(PANEL,16));return l;}
    void heading(LinearLayout p,String s){add(p,txt(s,19,Color.WHITE,true),0);}
    Button primary(String label,Runnable action){Button b=btn(label,action);b.setBackground(bg(ACCENT,12));b.setTextColor(0xff182031);b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return b;}
    void note(LinearLayout p,String s){add(p,txt(s,13,MUTED,false),6);}
    LinearLayout column(){LinearLayout p=new LinearLayout(this);p.setOrientation(LinearLayout.VERTICAL);return p;}
    void title(LinearLayout p,String eyebrow,String title,String description){add(p,txt(eyebrow,12,ACCENT,true),0);add(p,txt(title,30,Color.WHITE,true),6);note(p,description);}
    void tile(LinearLayout p,String label,String description,Runnable action,boolean main){
        LinearLayout card=panel();heading(card,label);note(card,description);add(card,main?primary("Abrir →",action):btn("Abrir →",action),12);add(p,card,12);
    }
    void build(){
        LinearLayout root=column();root.setBackgroundColor(BG);setContentView(root);
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(dp(20),dp(10),dp(14),dp(10));
        TextView logo=txt("BAND2",24,ACCENT,true);header.addView(logo,new LinearLayout.LayoutParams(0,-2,1));
        Button settings=btn("Ajustes",this::settings);header.addView(settings,new LinearLayout.LayoutParams(-2,-2));root.addView(header);
        pageTitle=txt("",12,MUTED,true);pageTitle.setPadding(dp(20),0,dp(20),dp(6));root.addView(pageTitle);
        FrameLayout frame=new FrameLayout(this);root.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
        for(int i=0;i<5;i++){ScrollView sc=new ScrollView(this);sc.setFillViewport(true);sc.setClipToPadding(false);LinearLayout p=column();p.setPadding(dp(20),dp(10),dp(20),dp(26));sc.addView(p);frame.addView(sc,new FrameLayout.LayoutParams(-1,-1));pages[i]=p;}
        body=pages[0];title(body,"ESTÚDIO PESSOAL","Encontre seu som.","Uma ideia, uma voz, infinitas possibilidades.");
        tile(body,"Preset Lab","Envie um beat e receba até 10 tratamentos vocais. Não precisa gravar a voz.",()->openPreset(false),true);
        tile(body,"Voice to Music","Cantarole ou grave uma melodia. Crie acompanhamento original em torno da sua voz.",()->showPage(2),false);
        tile(body,"Reference Lab","Compare características tonais e dinâmicas de uma referência com sua voz.",()->openPreset(true),false);
        tile(body,"Intelligence","Converse com o produtor musical local e peça alterações reais.",()->showPage(3),false);
        title(pages[1],"PRESET LAB","Seu tratamento vocal.","Crie a partir de um instrumental ou de uma referência.");
        LinearLayout mode=new LinearLayout(this);mode.setOrientation(LinearLayout.HORIZONTAL);
        Button beatMode=btn("A partir do beat",()->openPreset(false)),refMode=btn("Referência",()->openPreset(true));mode.addView(beatMode,new LinearLayout.LayoutParams(0,-2,1));mode.addView(refMode,new LinearLayout.LayoutParams(0,-2,1));add(pages[1],mode,12);
        title(pages[2],"STUDIO","Da voz à música.","Grave sua ideia, escolha o estilo e produza o instrumental.");
        workspace=column();
        assetPanel=panel();heading(assetPanel,"01 / Áudio de entrada");
        recordingLabel=txt("Nenhum áudio selecionado",14,MUTED,false);add(assetPanel,recordingLabel,8);
        waveform=new WaveformView(this);assetPanel.addView(waveform,new LinearLayout.LayoutParams(-1,dp(78)));
        beatOnly=new CheckBox(this);beatOnly.setChecked(getPreferences(0).getBoolean("beatOnly",false));
        beatOnly.setOnCheckedChangeListener((v,checked)->getPreferences(0).edit().putBoolean("beatOnly",checked).apply());
        record=btn("Gravar minha ideia",this::toggleRecord);add(assetPanel,record,6);
        importButton=primary("Importar áudio",()->{pendingBeat=currentPage==1&&!referenceMode;pick(IMPORT);});add(assetPanel,importButton,6);
        add(assetPanel,btn("Vocal / faixa adicional",()->pick(BACKING)),6);
        add(assetPanel,btn("Adicionar referência",()->pick(REFERENCE)),4);
        add(assetPanel,btn("Limpar faixas adicionais",()->{if(!busy){backing=reference=null;previewVoice=null;status.setText("Faixas adicionais removidas.");if(beatOnly.isChecked()){wet=mix=mastered=null;updateButtons();}}}),4);
        add(workspace,assetPanel,12);
        analysisPanel=panel();heading(analysisPanel,"02 / Análise");report=txt("Importe áudio para analisar tempo, tonalidade e distribuição espectral.",14,MUTED,false);add(analysisPanel,report,8);
        analyze=btn("Reanalisar",()->{if(source!=null&&!busy)runAnalysis(source);});add(analysisPanel,analyze,8);add(workspace,analysisPanel,12);
        createPanel=panel();heading(createPanel,"03 / Direção criativa");note(createPanel,"Escolha o estilo ou use a sugestão automática. O resultado é editável.");
        styles=new Spinner(this);ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Automático","Emo Trap","Funk","Drill","R&B","Pop","Boombap"});styles.setAdapter(adapter);add(createPanel,styles,6);
        tempoLabel=txt("Tempo: 120 BPM",14,Color.WHITE,false);add(createPanel,tempoLabel,10);tempo=new SeekBar(this);tempo.setMax(140);tempo.setProgress(60);add(createPanel,tempo,0);tempo.setOnSeekBarChangeListener(listener(()->tempoLabel.setText("Tempo: "+(60+tempo.getProgress())+" BPM")));
        countLabel=txt("Variações: 3",14,Color.WHITE,false);add(createPanel,countLabel,5);count=new SeekBar(this);count.setMax(9);count.setProgress(2);add(createPanel,count,0);count.setOnSeekBarChangeListener(listener(()->countLabel.setText("Variações: "+(count.getProgress()+1))));
        generate=primary("Gerar presets",this::generate);add(createPanel,generate,12);
        options=column();add(createPanel,options,8);add(workspace,createPanel,12);
        resultPanel=panel();heading(resultPanel,"04 / Resultado");presetReport=txt("Seu resultado aparecerá aqui.",14,MUTED,false);add(resultPanel,presetReport,10);
        editPreset=btn("Editar cadeia de efeitos",this::editPreset);add(resultPanel,editPreset,10);
        add(resultPanel,btn("Otimizar com medidas de áudio",this::optimize),4);
        add(resultPanel,btn("Restaurar revisão anterior",()->{if(previousPreset!=null&&!busy)applyPreset(previousPreset);}),4);
        aiImprove=btn("Pedir melhoria à Intelligence",()->{showPage(3);instruction.requestFocus();});add(resultPanel,aiImprove,4);
        zeroBleed=primary("Gravar sem fone • ZERO BLEED",this::openZeroBleed);add(resultPanel,zeroBleed,10);
        export=primary("Exportar resultado",this::export);add(resultPanel,export,8);
        add(resultPanel,btn("Salvar na biblioteca",this::saveAsset),4);add(workspace,resultPanel,12);
        productionPanel=panel();heading(productionPanel,"Escuta / A-B");
        playDry=btn("Original",()->play(beatOnly.isChecked()&&previewVoice!=null?previewVoice:source,"original"));add(productionPanel,playDry,7);
        playBeat=btn("Instrumental",()->play(beat,"beat"));add(productionPanel,playBeat,3);
        playWet=btn("Vocal tratado",()->play(wet,"vocal"));add(productionPanel,playWet,3);
        playMix=btn("Mix",()->play(mix,"mix"));add(productionPanel,playMix,3);
        add(productionPanel,btn("Parar",this::cancelPlayback),3);add(workspace,productionPanel,12);
        studioExtras=panel();heading(studioExtras,"Mixer / produção");tuning=slider(studioExtras,"Correção vocal",45);voiceGain=slider(studioExtras,"Vocal",85);beatGain=slider(studioExtras,"Instrumental",65);
        useMaster=new CheckBox(this);useMaster.setText("Masterização básica");useMaster.setTextColor(Color.WHITE);useMaster.setChecked(true);add(studioExtras,useMaster,4);
        add(studioExtras,btn("Aplicar ajustes",()->{if(selectedPreset!=null)applyPreset(selectedPreset);}),5);
        add(studioExtras,btn("Ouvir master",()->play(mastered,"master")),3);
        add(studioExtras,btn("Faixas do instrumental",this::stemDialog),3);add(workspace,studioExtras,12);
        LinearLayout chat=pages[3];title(chat,"INTELLIGENCE","Seu produtor musical.","Pergunte, anexe áudio ou peça alterações. O modelo local recebe medidas reais do projeto.");
        modelStatus=txt(LocalAI.available(this)?"Modelo incluído · processamento local":"Edição sem modelo. Use BAND2 Full ou Performance.",13,MUTED,false);add(chat,modelStatus,12);
        chatLog=txt("Nenhuma mensagem. Comece com uma pergunta sobre música.",15,Color.WHITE,false);chatLog.setPadding(dp(14),dp(14),dp(14),dp(14));chatLog.setBackground(bg(PANEL,14));chatLog.setTextIsSelectable(true);add(chat,chatLog,12);
        add(chat,btn("Anexar beat",()->{if(!busy&&!recordingNow){pendingBeat=true;pick(IMPORT);}}),8);
        instruction=new EditText(this);instruction.setHint("Converse com seu produtor…");instruction.setTextColor(Color.WHITE);instruction.setHintTextColor(MUTED);instruction.setMinLines(2);instruction.setMaxLines(5);instruction.setPadding(dp(12),dp(10),dp(12),dp(10));instruction.setBackground(bg(PANEL,12));add(chat,instruction,8);
        sendChat=primary("Enviar",this::chat);add(chat,sendChat,6);add(chat,btn("Interromper IA",()->{if(aiRunning){LocalAI.cancel();status.setText("Cancelando IA…");}}),4);add(chat,btn("Nova conversa",()->{if(!busy){history.clear();liveReply="";persistChat();chatLog.setText("Nova conversa.");}}),5);
        restoreChat();
        title(pages[4],"BIBLIOTECA","Seu trabalho.","Presets e projetos salvos neste aparelho.");
        add(pages[4],btn("Abrir projeto anterior",()->{showPage(2);openProject();}),12);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);progress.setVisibility(View.GONE);root.addView(progress,new LinearLayout.LayoutParams(-1,dp(3)));
        status=txt("Pronto · offline",12,MUTED,false);status.setPadding(dp(20),dp(5),dp(20),dp(5));root.addView(status);
        LinearLayout bar=new LinearLayout(this);bar.setPadding(dp(5),dp(5),dp(5),dp(5));bar.setBackgroundColor(0xff181b22);
        String[] labels={"Início","Presets","Studio","IA","Biblioteca"};String[] glyph={"⌂","≡","▥","✦","▤"};
        for(int i=0;i<5;i++){final int n=i;nav[i]=btn(glyph[i]+"\n"+labels[i],()->showPage(n));nav[i].setTextSize(11);nav[i].setPadding(dp(2),dp(5),dp(2),dp(5));bar.addView(nav[i],new LinearLayout.LayoutParams(0,dp(58),1));}
        root.addView(bar);showPage(0);updateButtons();
    }
    void showPage(int n){
        if((busy||recordingNow)&&n!=currentPage&&!(aiRunning&&(n==0||n==3||n==4)))return;
        currentPage=n;for(int i=0;i<5;i++){((View)pages[i].getParent()).setVisibility(i==n?View.VISIBLE:View.GONE);nav[i].setTextColor(i==n?ACCENT:MUTED);nav[i].setBackground(bg(i==n?0xff30394c:0xff181b22,10));}
        String[] labels={"HOME","PRESET LAB","STUDIO","INTELLIGENCE","LIBRARY"};pageTitle.setText(labels[n]);
        if(n==1||n==2){if(workspace.getParent()!=null)((android.view.ViewGroup)workspace.getParent()).removeView(workspace);add(pages[n],workspace,0);configureWorkspace();}
        if(n==4)refreshLibrary();
    }
    void openPreset(boolean ref){if(busy||recordingNow)return;referenceMode=ref;showPage(1);}
    void configureWorkspace(){
        boolean lab=currentPage==1;boolean wantBeat=lab&&!referenceMode;
        boolean matching=source==null||beatOnly.isChecked()==wantBeat;analysisPanel.setVisibility(matching?View.VISIBLE:View.GONE);createPanel.setVisibility(matching?View.VISIBLE:View.GONE);resultPanel.setVisibility(matching?View.VISIBLE:View.GONE);productionPanel.setVisibility(matching?View.VISIBLE:View.GONE);if(!matching){status.setText(wantBeat?"Importe um beat para iniciar este fluxo.":"Importe ou grave um vocal para iniciar este fluxo.");}
        importButton.setText(wantBeat?"Importar beat":lab?"Importar vocal seco":"Importar ideia vocal");
        record.setVisibility(wantBeat?View.GONE:View.VISIBLE);generate.setText(wantBeat?"Gerar presets para o beat":lab?"Reconstruir tratamento":"Criar instrumentais");
        studioExtras.setVisibility(lab?View.GONE:View.VISIBLE);updateButtons();
    }
    void settings(){new android.app.AlertDialog.Builder(this).setTitle("Diagnóstico / IA").setMessage(LocalAI.diagnostics(this)+"\nÁudio: mono 22,05 kHz, até 300 segundos nesta edição.").setPositiveButton("Fechar",null).setNegativeButton("Exportar diagnóstico",(d,w)->exportDiagnostics()).setNeutralButton("Testar IA",(d,w)->{if(busy||recordingNow)return;task("Executando autoteste real de IA…",()->{String result=LocalAI.inference(this,"Responda em português brasileiro.","Explique em uma frase o que faz um compressor de áudio.",80);runOnUiThread(()->{state(false,"Autoteste de IA concluído.");new android.app.AlertDialog.Builder(this).setTitle("Resposta real do modelo").setMessage(result).setPositiveButton("Fechar",null).show();});});}).show();}
    void exportDiagnostics(){if(busy||recordingNow)return;startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"BAND2-diagnostico.txt"),DIAGNOSTIC);}
    void writeDiagnostics(Uri uri){String details="BAND2 0.5.0\nAndroid: "+android.os.Build.VERSION.RELEASE+"\nDispositivo: "+android.os.Build.MANUFACTURER+" "+android.os.Build.MODEL+"\n"+LocalAI.diagnostics(this)+"\nEstado: "+status.getText()+"\nÚltima medição: "+LocalAI.lastTiming;task("Exportando diagnóstico…",()->{OutputStream out=getContentResolver().openOutputStream(uri,"w");if(out==null)throw new IOException("Destino indisponível");try(OutputStream o=out){o.write(details.getBytes(java.nio.charset.StandardCharsets.UTF_8));}runOnUiThread(()->state(false,"Diagnóstico exportado."));});}
    void stemDialog(){if(stems==null){status.setText("Gere um instrumental primeiro.");return;}String[] names={"Bateria","Baixo","Harmonia","Melodia"};new android.app.AlertDialog.Builder(this).setTitle("Faixas geradas").setItems(names,(d,i)->play(new float[][]{stems.drums,stems.bass,stems.harmony,stems.melody}[i],names[i])).show();}
    void saveAsset(){
        if(selectedPreset==null||busy)return;
        if(!beatOnly.isChecked()){saveProject();return;}
        try{File dir=new File(getFilesDir(),"presets");dir.mkdirs();File f=new File(dir,System.currentTimeMillis()+".json");try(Writer w=new FileWriter(f)){w.write(StudioDSP.json(selectedPreset));}status.setText("Preset salvo na biblioteca.");}catch(Exception e){status.setText("Falha ao salvar: "+e.getMessage());}
    }
    void refreshLibrary(){
        LinearLayout p=pages[4];while(p.getChildCount()>4)p.removeViewAt(p.getChildCount()-1);
        File projects=new File(getFilesDir(),"projects");File[] projectFiles=projects.listFiles(d->d.isDirectory()&&new File(d,"project.bin").isFile());if(projectFiles!=null){Arrays.sort(projectFiles,Comparator.comparingLong(File::lastModified).reversed());for(File dir:projectFiles){String when=new java.text.SimpleDateFormat("dd/MM HH:mm:ss",Locale.getDefault()).format(new Date(dir.lastModified()));add(p,btn("Projeto · "+when,()->{if(!busy&&!recordingNow){showPage(2);openProject(dir);}}),7);}}
        File takes=new File(getFilesDir(),"zero-bleed");File[] folders=takes.listFiles(File::isDirectory);if(folders!=null){Arrays.sort(folders,Comparator.comparingLong(File::lastModified).reversed());for(File d:folders){if(!new File(d,"instrumental.wav").isFile()||!new File(d,"preset.json").isFile()||!new File(d,"microfone-original.wav").isFile())continue;String when=new java.text.SimpleDateFormat("dd/MM HH:mm",Locale.getDefault()).format(new Date(d.lastModified()));add(p,btn("ZERO BLEED · "+when,()->{if(!busy){Intent i=new Intent(this,ZeroBleedActivity.class);i.putExtra("takeDir",d.getAbsolutePath());startActivity(i);}}),7);}}
        File dir=new File(getFilesDir(),"presets");File[] files=dir.listFiles((f,n)->n.endsWith(".json"));
        if(files==null||files.length==0){note(p,"Nenhum preset salvo.");return;}Arrays.sort(files,Comparator.comparing(File::getName).reversed());
        for(File f:files){String when=new java.text.SimpleDateFormat("dd/MM HH:mm",Locale.getDefault()).format(new Date(f.lastModified()));add(p,btn("Preset · "+when,()->{try{String s=new String(java.nio.file.Files.readAllBytes(f.toPath()),java.nio.charset.StandardCharsets.UTF_8);AudioEngine.Preset saved=StudioDSP.parse(s);new android.app.AlertDialog.Builder(this).setTitle("Preset salvo").setMessage(saved.guide()).setPositiveButton("Copiar",(d,x)->{android.content.ClipboardManager cb=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);cb.setPrimaryClip(ClipData.newPlainText("BAND2",saved.guide()));}).setNegativeButton("Fechar",null).show();}catch(Exception e){status.setText("Preset inválido.");}}),7);}
    }
    void persistChat(){while(history.size()>60)history.remove(0);getPreferences(0).edit().putString("chat",new org.json.JSONArray(history).toString()).apply();}
    void restoreChat(){try{org.json.JSONArray a=new org.json.JSONArray(getPreferences(0).getString("chat","[]"));for(int i=0;i<a.length();i++)history.add(a.getString(i));refreshChat();}catch(Exception ignored){}}
    void refreshChat(){if(!history.isEmpty())chatLog.setText(String.join("\n\n",history)+(liveReply.isEmpty()?"":"\n\nBAND2\n"+liveReply));}
    void chat(){
        if(busy||recordingNow||aiRunning)return;String prompt=instruction.getText().toString().trim();if(prompt.isEmpty())return;
        if(!LocalAI.available(this)){status.setText(LocalAI.diagnostics(this));return;}
        if(prompt.length()>2000){status.setText("Use até 2000 caracteres por mensagem.");return;}instruction.setText("");liveReply="";history.add("Você\n"+prompt);refreshChat();persistChat();
        final String context=analysis==null?"No audio attached":("BPM "+analysis.bpm+"; key "+analysis.key()+"; "+(features==null?"":features.summary())+"; source "+(beatOnly.isChecked()?"instrumental, no measured vocal":"vocal")+"; current preset "+(selectedPreset==null?"none":StudioDSP.json(selectedPreset))+"; style "+style);
        final String recent=String.join("\n",history.subList(Math.max(0,history.size()-6),history.size()));
        aiRunning=true;
        task("IA local está processando…",()->{
            LocalAI.Reply r;
            try{r=LocalAI.converse(this,context,recent,new LocalAI.Stream(){
                public void update(String text){runOnUiThread(()->{if(!destroyed&&aiRunning){liveReply=text;refreshChat();status.setText("IA respondendo…");}});}
                public void stage(String name){runOnUiThread(()->{if(!destroyed&&aiRunning)status.setText(name);});}
            });}catch(Exception|OutOfMemoryError e){runOnUiThread(()->{if(destroyed)return;aiRunning=false;if(!liveReply.isEmpty())history.add("BAND2\n"+liveReply+"\n[Resposta interrompida]");liveReply="";persistChat();refreshChat();state(false,"IA: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage()));});return;}
            runOnUiThread(()->{if(destroyed)return;aiRunning=false;liveReply="";history.add("BAND2\n"+r.message);refreshChat();persistChat();state(false,"Resposta da IA recebida.");
                if(r.action.equals("preset")&&selectedPreset!=null&&r.values!=null){try{double[] v=StudioDSP.values(selectedPreset);String[] keys={"highPass","threshold","ratio","drive","delayMix","reverbMix","delayMs"};for(int i=0;i<keys.length;i++)if(r.values.has(keys[i]))v[i]=r.values.getDouble(keys[i]);applyPreset(StudioDSP.valid(selectedPreset.name+" • IA",v));}catch(Exception e){status.setText("Alteração inválida. Preset preservado.");}}
                else if(r.action.equals("generate")&&analysis!=null){if(r.count>=1&&r.count<=10)count.setProgress(r.count-1);if(r.bpm>=60&&r.bpm<=200)tempo.setProgress(r.bpm-60);if(r.style!=null)for(int i=0;i<styles.getCount();i++)if(r.style.equalsIgnoreCase(String.valueOf(styles.getItemAtPosition(i))))styles.setSelection(i);if(beatOnly.isChecked()){referenceMode=false;showPage(1);}else showPage(2);generate();}
                else if(!r.action.equals("none"))status.setText("Ação não disponível neste contexto.");
            });
        });
    }
    SeekBar.OnSeekBarChangeListener listener(Runnable r){return new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int p,boolean u){r.run();}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}};}
    void updateButtons(){
        boolean ok=!busy&&!recordingNow;importButton.setEnabled(ok);record.setEnabled(!busy);if(sendChat!=null)sendChat.setEnabled(ok);
        analyze.setEnabled(ok&&source!=null);generate.setEnabled(ok&&analysis!=null);
        playDry.setEnabled(ok&&source!=null);playBeat.setEnabled(ok&&beat!=null);playWet.setEnabled(ok&&wet!=null);playMix.setEnabled(ok&&mix!=null);export.setEnabled(ok&&selectedPreset!=null);beatOnly.setEnabled(ok);editPreset.setEnabled(ok&&selectedPreset!=null);aiImprove.setEnabled(ok&&selectedPreset!=null);zeroBleed.setVisibility(beatOnly.isChecked()?View.VISIBLE:View.GONE);zeroBleed.setEnabled(ok&&beatOnly.isChecked()&&selectedPreset!=null&&source!=null);
        for(int i=0;i<options.getChildCount();i++)options.getChildAt(i).setEnabled(ok);
    }
    void state(boolean b,String s){busy=b;progress.setVisibility(b?View.VISIBLE:View.GONE);status.setText(s);updateButtons();}
    interface Job {void run()throws Exception;}
    void task(String label,Job j){
        if(busy||recordingNow||destroyed)return;stopPlayer();state(true,label);
        worker.execute(()->{try{j.run();}catch(OutOfMemoryError e){runOnUiThread(()->{if(!destroyed)state(false,"Memória insuficiente. Feche outros aplicativos ou use Performance/um áudio menor.");});}catch(Exception e){runOnUiThread(()->{if(!destroyed)state(false,"Erro: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage()));});}});
    }
    void toggleRecord(){
        if(busy&&!recordingNow)return;
        if(recordingNow){
            try{recorder.stop();}catch(RuntimeException e){releaseRecorder();recordingNow=false;record.setText("Gravar minha ideia");state(false,"Gravação curta ou interrompida. Tente novamente.");return;}
            releaseRecorder();recordingNow=false;record.setText("Gravar minha ideia");updateButtons();loadRole(Uri.fromFile(recording),true,false);return;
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
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] g){super.onRequestPermissionsResult(req,p,g);if(req==MIC&&g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED)toggleRecord();else if(req==MIC)status.setText("Permita o microfone nos ajustes do Android.");}
    void load(Uri uri,boolean persist){loadRole(uri,persist,beatOnly.isChecked());}
    void loadRole(Uri uri,boolean persist,boolean role){
        task("Decodificando e analisando áudio…",()->{
            float[] audio=AudioIO.decode(this,uri);
            AudioEngine.Analysis a=AudioEngine.analyze(audio,!role);MusicFeatures.Result f=MusicFeatures.analyze(audio);if(role){a.root=f.root;a.minor=f.minor;a.keyConfidence=f.keyConfidence;}
            File savedOriginal=null;if(persist&&role){File tmp=new File(getFilesDir(),"latest-original-beat.tmp");File dest=new File(getFilesDir(),"latest-original-beat");try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new BufferedOutputStream(new FileOutputStream(tmp))){if(in==null)throw new IOException("Origem indisponível");byte[] buf=new byte[65536];long total=0;int n;while((n=in.read(buf))!=-1){total+=n;if(total>256L*1024*1024)throw new IOException("Arquivo original muito grande");out.write(buf,0,n);}}catch(Exception e){tmp.delete();}if(tmp.isFile()&&tmp.renameTo(dest)){savedOriginal=dest;String ext="audio";String mime=getContentResolver().getType(uri);if(mime!=null){String e=android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);if(e!=null&&e.matches("[a-zA-Z0-9]{1,8}"))ext=e;}getPreferences(0).edit().putString("originalBeatExt",ext).apply();}else dest.delete();}
            if(persist){File dest=new File(getFilesDir(),"latest.wav");File temp=new File(getFilesDir(),"latest.tmp");try(OutputStream o=new BufferedOutputStream(new FileOutputStream(temp))){AudioEngine.wav(o,audio);}if(!temp.renameTo(dest))throw new IOException("Não foi possível salvar o áudio.");}
            final File original=savedOriginal;runOnUiThread(()->{if(persist)originalBeatFile=original;beatOnly.setChecked(role);features=f;setSource(audio,a);});
        });
    }
    void runAnalysis(float[] a){final boolean role=beatOnly.isChecked();task("Analisando…",()->{AudioEngine.Analysis result=AudioEngine.analyze(a,!role);MusicFeatures.Result f=MusicFeatures.analyze(a);if(role){result.root=f.root;result.minor=f.minor;result.keyConfidence=f.keyConfidence;}runOnUiThread(()->{features=f;analysis=result;report.setText("Tempo estimado: "+(result.bpm>0?Math.round(result.bpm)+" BPM":"indeterminado")+"\n"+f.summary());state(false,"Análise atualizada; faixas preservadas.");});});}
    void setSource(float[] a,AudioEngine.Analysis r){
        source=a;analysis=r;stems=null;previewVoice=null;backing=null;reference=null;candidates.clear();waveform.setAudio(a);beat=wet=mix=mastered=null;selectedPreset=previousPreset=null;options.removeAllViews();
        recordingLabel.setText(String.format(Locale.US,"Áudio carregado • %.1f s • mono 22,05 kHz",a.length/(double)AudioEngine.SR));
        String key=r.notes.isEmpty()&&!beatOnly.isChecked()?"Indeterminada":r.key()+(r.keyConfidence<.12?" (baixa confiança)":" (estimativa)");
        String t=r.bpm>0?String.format(Locale.US,"%.1f BPM (confiança %.2f)",r.bpm,r.tempoConfidence):"Indeterminado — escolha um BPM";
        report.setText("Tempo: "+t+"\nTonalidade: "+key+"\nNotas monofônicas detectadas: "+r.notes.size()+"\nPico: "+String.format(Locale.US,"%.1f dBFS",20*Math.log10(Math.max(.00001,r.peak)))+(features==null?"":"\n"+features.summary())+"\nEstilos são sugestões criativas, não classificação neural.");
        if(beatOnly.isChecked()&&features!=null&&features.keyConfidence>.05){report.append("\nTonalidade espectral candidata: "+features.key());}
        if(r.bpm>0)tempo.setProgress((int)AudioEngine.clip(Math.round(r.bpm)-60,0,140));
        presetReport.setText("Gere uma produção para obter os parâmetros.");state(false,"Análise concluída.");if(currentPage==1||currentPage==2)configureWorkspace();
    }
    void generate(){
        if(analysis==null||busy)return;
        if(currentPage==1&&beatOnly.isChecked()==referenceMode){status.setText(referenceMode?"Importe seu vocal seco.":"Importe um instrumental neste fluxo.");return;}
        if(currentPage==2&&beatOnly.isChecked()){status.setText("Grave ou importe um vocal para criar música.");return;}
        variants=count.getProgress()+1;style=String.valueOf(styles.getSelectedItem());if(style.equals("Automático"))style=PresetLab.suggest(analysis,features);bpm=60+tempo.getProgress();
        options.removeAllViews();candidates.clear();if(beatOnly.isChecked())candidates.addAll(PresetLab.create(analysis,features,style,bpm,variants));
        for(int i=0;i<variants;i++){final int index=i;String name=beatOnly.isChecked()?candidates.get(i).name:"Instrumental "+(i+1);add(options,btn(name+" →",()->render(index)),4);}
        render(0);
    }
    void render(int index){
        if(source==null||busy)return;
        if(currentPage==1&&referenceMode&&reference==null){status.setText("Adicione uma referência para comparar.");return;}
        if(beatOnly.isChecked()){
            if(index<0||(!candidates.isEmpty()&&index>=candidates.size())){status.setText("Variação indisponível. Gere novamente.");return;}selectedPreset=candidates.isEmpty()?PresetLab.create(analysis,features,style,bpm,1).get(0):candidates.get(index);selected=index;beat=source;wet=mix=mastered=null;
            presetReport.setText(PresetLab.explain(selectedPreset,analysis,features)+"\n"+StudioDSP.bandlab(selectedPreset,analysis)+"\nSem vocal: parâmetros de compressão são pontos de partida. Importe voz separada para avaliação audível.");
            state(false,"Preset sugerido sem processar o instrumental.");if(previewVoice!=null)renderPresetVoice(selectedPreset);return;
        }
        final float[] s=source;final AudioEngine.Analysis a=analysis;final String genre=style;final double tempoValue=bpm;final float[] ext=backing,ref=reference;final boolean referenceOnly=currentPage==1&&referenceMode;final double strength=tuning.getProgress()/100.0,vg=voiceGain.getProgress()/100.0,bg=beatGain.getProgress()/100.0;final boolean master=useMaster.isChecked();
        task("Sintetizando instrumental e aplicando efeitos…",()->{
            AudioEngine.Instrumental parts=ext==null&&!referenceOnly?AudioEngine.instrumental(s,a,genre,index,tempoValue):null;
            float[] b=parts!=null?parts.mix:ext!=null?Arrays.copyOf(ext,Math.max(ext.length,s.length)):new float[s.length];AudioEngine.Preset p=AudioEngine.preset(a,genre,index);
            p=StudioDSP.withTempo(p,tempoValue);if(ref!=null)p=StudioDSP.match(s,ref,p);final AudioEngine.Preset chosen=p;
            float[] w=AudioEngine.process(StudioDSP.tune(s,a,strength),p),m=StudioDSP.mix(w,b,vg,bg);float[] finalMaster=master?StudioDSP.master(m):m;
            runOnUiThread(()->{stems=parts;beat=b;wet=w;mix=m;mastered=finalMaster;selectedPreset=chosen;selected=index;presetReport.setText("Versão "+(index+1)+"\n"+chosen.guide()+"\n"+StudioDSP.bandlab(chosen,a));state(false,"Versão "+(index+1)+" pronta. Compare as faixas.");});
        });
    }
    void openZeroBleed(){
        if(busy||recordingNow||!beatOnly.isChecked()||source==null||selectedPreset==null)return;
        final float[] b=source;final AudioEngine.Preset p=selectedPreset;final int key=analysis.root;final boolean minor=analysis.minor;final double tempo=bpm;
        task("Preparando ZERO BLEED…",()->{File f=AudioIO.write(this,"zero-bleed-input",b);runOnUiThread(()->{state(false,"ZERO BLEED");Intent i=new Intent(this,ZeroBleedActivity.class);i.putExtra("beatPath",f.getAbsolutePath());i.putExtra("preset",StudioDSP.json(p));i.putExtra("presetName",p.name);i.putExtra("key",key);i.putExtra("minor",minor);i.putExtra("bpm",tempo);if(originalBeatFile!=null&&originalBeatFile.isFile()){i.putExtra("originalPath",originalBeatFile.getAbsolutePath());i.putExtra("originalExt",getPreferences(0).getString("originalBeatExt","audio"));}startActivityForResult(i,ZERO_BLEED);});});
    }
    void acceptZeroBleed(Intent data){
        String path=data.getStringExtra("isolatedPath");if(path==null||!beatOnly.isChecked()||selectedPreset==null)return;
        task("Carregando vocal isolado…",()->{float[] v=ZeroBleedCapture.read(new File(path),AudioEngine.SR);runOnUiThread(()->{previewVoice=v;state(false,"Vocal ZERO BLEED importado.");renderPresetVoice(selectedPreset);});});
    }
    void renderPresetVoice(AudioEngine.Preset p){final float[] v=previewVoice,b=source;task("Renderizando vocal de teste…",()->{AudioEngine.Analysis va=AudioEngine.analyze(v);if(features!=null){va.root=features.root;va.minor=features.minor;}float[] w=AudioEngine.process(StudioDSP.tune(v,va,.45),p),m=StudioDSP.mix(w,b,.85,.65);runOnUiThread(()->{wet=w;mix=m;mastered=StudioDSP.master(m);state(false,"Prévia vocal disponível.");});});}
    void stopPlayer(){if(player!=null){try{player.release();}catch(Exception ignored){}player=null;}}
    void cancelPlayback(){playbackEpoch++;stopPlayer();if(preparingPlayback){preparingPlayback=false;state(false,"Reprodução interrompida.");}else if(!busy)status.setText("Reprodução interrompida.");}
    void play(float[] data,String label){
        if(data==null||busy||recordingNow)return;
        final int epoch=++playbackEpoch;preparingPlayback=true;
        task("Preparando reprodução…",()->{
            File f;try{f=AudioIO.write(this,"preview-"+epoch,data);}catch(Exception e){runOnUiThread(()->{if(epoch==playbackEpoch&&!destroyed){preparingPlayback=false;state(false,"Erro de reprodução: "+e.getMessage());}});return;}
            runOnUiThread(()->{if(destroyed||epoch!=playbackEpoch){f.delete();return;}try{player=new MediaPlayer();player.setDataSource(f.getAbsolutePath());f.delete();player.setOnPreparedListener(p->{if(destroyed||p!=player||epoch!=playbackEpoch)return;try{p.start();preparingPlayback=false;state(false,"Reproduzindo "+label);}catch(Exception e){preparingPlayback=false;stopPlayer();state(false,"Erro de reprodução: "+e.getMessage());}});player.setOnCompletionListener(p->{if(p==player){stopPlayer();status.setText("Reprodução concluída.");}});player.setOnErrorListener((p,a,b)->{if(p==player){preparingPlayback=false;stopPlayer();state(false,"Falha na reprodução: "+a+"/"+b);}return true;});player.prepareAsync();}catch(Exception e){preparingPlayback=false;f.delete();stopPlayer();state(false,"Erro de reprodução: "+e.getMessage());}});
        });
    }
    void export(){if(selectedPreset==null||busy)return;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE,"BAND2-producao.zip");startActivityForResult(i,EXPORT);}
    void writeExport(Uri uri){
        if(selectedPreset==null)return;final float[] s=beatOnly.isChecked()&&previewVoice!=null?previewVoice:source,b=beat,w=wet,m=mix,ms=mastered;final AudioEngine.Preset p=selectedPreset;final AudioEngine.Instrumental parts=stems;final double t=bpm;final String genre=style;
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
    @Override protected void onActivityResult(int req,int res,Intent d){super.onActivityResult(req,res,d);if(res!=RESULT_OK||d==null)return;if(req==ZERO_BLEED){acceptZeroBleed(d);return;}if(d.getData()==null)return;if(req==IMPORT){if(!busy)loadRole(d.getData(),true,pendingBeat);}if(req==DIAGNOSTIC){writeDiagnostics(d.getData());return;}if(req==EXPORT)writeExport(d.getData());if(req==BACKING||req==REFERENCE){final Uri u=d.getData();task("Analisando faixa adicional…",()->{float[] x=AudioIO.decode(this,u);runOnUiThread(()->{if(req==BACKING){if(beatOnly.isChecked())previewVoice=x;else backing=x;}else reference=x;state(false,req==BACKING?(beatOnly.isChecked()?"Vocal de teste importado.":"Instrumental importado."):"Referência importada.");if(req==BACKING&&beatOnly.isChecked()&&selectedPreset!=null)renderPresetVoice(selectedPreset);});});}if(req==MODEL){final Uri u=d.getData();task("Importando modelo local…",()->{LocalAI.install(this,u);runOnUiThread(()->state(false,"Modelo importado. Use Revisar com IA local."));});}}
    SeekBar slider(LinearLayout p,String title,int value){TextView l=txt(title+": "+value+"%",13,MUTED,false);add(p,l,8);SeekBar s=new SeekBar(this);s.setMax(100);s.setProgress(value);s.setOnSeekBarChangeListener(listener(()->l.setText(title+": "+s.getProgress()+"%")));add(p,s,0);return s;}
    void pick(int code){if(busy||recordingNow)return;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(code==MODEL?"*/*":"audio/*").addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,code);}
    void applyPreset(AudioEngine.Preset p){
        if(source==null||beat==null||busy||recordingNow)return;
        if(beatOnly.isChecked()){previousPreset=selectedPreset;selectedPreset=p;if(selected>=0&&selected<candidates.size())candidates.set(selected,p);presetReport.setText(PresetLab.explain(p,analysis,features)+"\n"+StudioDSP.bandlab(p,analysis));state(false,"Preset atualizado.");if(previewVoice!=null)renderPresetVoice(p);return;}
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
    void optimize(){if(selectedPreset==null||busy||recordingNow)return;if(beatOnly.isChecked()&&previewVoice==null){status.setText("A otimização medida precisa de uma gravação vocal.");return;}final AudioEngine.Preset p=selectedPreset;final float[] s=beatOnly.isChecked()?previewVoice:source;task("Avaliando dinâmica e brilho…",()->{AudioEngine.Preset revised=StudioDSP.optimize(s,p);runOnUiThread(()->{state(false,"Análise concluída.");applyPreset(revised);});});}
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
        task("Salvando projeto…",()->{File f=new File(new File(getFilesDir(),"projects"),UUID.randomUUID().toString());if(!f.isDirectory()&&!f.mkdirs())throw new IOException("Diretório indisponível.");
            StudioDSP.save(f,s,b,p,t,genre);runOnUiThread(()->state(false,"Projeto salvo localmente."));});
    }
    void openProject(){File root=new File(getFilesDir(),"projects");File[] dirs=root.listFiles(d->d.isDirectory()&&new File(d,"project.bin").isFile());if(dirs!=null&&dirs.length>0){Arrays.sort(dirs,Comparator.comparingLong(File::lastModified).reversed());openProject(dirs[0]);}else openProject(new File(getFilesDir(),"project"));}
    void openProject(File f){
        if(busy||recordingNow)return;task("Abrindo projeto…",()->{StudioDSP.Project p=StudioDSP.open(f);AudioEngine.Analysis a=AudioEngine.analyze(p.source);
            runOnUiThread(()->{beatOnly.setChecked(false);features=null;setSource(p.source,a);beat=p.beat;backing=null;reference=null;bpm=p.bpm;style=p.genre;tempo.setProgress((int)bpm-60);applyPreset(p.preset);});});
    }
    @Override protected void onDestroy(){destroyed=true;LocalAI.cancel();stopPlayer();releaseRecorder();worker.shutdownNow();super.onDestroy();}
    @Override public void onTrimMemory(int level){super.onTrimMemory(level);if(level>=android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW&&!busy&&!aiRunning&&!destroyed)worker.execute(LocalAI::unload);}
}
