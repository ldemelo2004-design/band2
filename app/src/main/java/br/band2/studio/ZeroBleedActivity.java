package br.band2.studio;
import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

public final class ZeroBleedActivity extends Activity {
 static final int MIC=81,EXPORT=82,BG=0xff121418,PANEL=0xff1b1e24,ACCENT=0xffd9e3ff,MUTED=0xffa3a9b5;
 final ExecutorService worker=Executors.newSingleThreadExecutor();
 ZeroBleedCapture capture; ZeroBleedCapture.Take take;
 float[] beat; AudioEngine.Preset preset;int key;boolean minor;double bpm;
 boolean busy,recording,ready;volatile Thread recoveryThread;volatile boolean cancelRecovery;volatile boolean closing;
 TextView status,timer,level,quality;ProgressBar meter;Button start,stop,export,apply;
 SeekBar monitor,strength;LinearLayout result;WaveformView waveform;MediaPlayer player;File sessionDir;boolean reopening;
 int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
 TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
 GradientDrawable bg(int color){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(14));return d;}
 LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
 void add(LinearLayout l,View v,int gap){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(gap);l.addView(v,p);}
 Button button(String s,Runnable a,boolean primary){Button b=new Button(this);b.setAllCaps(false);b.setText(s);b.setTextColor(primary?BG:Color.WHITE);b.setBackground(bg(primary?ACCENT:0xff292e38));b.setMinHeight(dp(48));b.setOnClickListener(v->a.run());return b;}
 SeekBar slider(LinearLayout l,String label,int initial){TextView t=text(label+" "+initial+"%",13,MUTED,false);add(l,t,12);SeekBar s=new SeekBar(this);s.setMax(100);s.setProgress(initial);s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int p,boolean user){t.setText(label+" "+p+"%");}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});add(l,s,2);return s;}
 @Override public void onCreate(Bundle b){
  super.onCreate(b);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
  key=getIntent().getIntExtra("key",0);minor=getIntent().getBooleanExtra("minor",false);bpm=getIntent().getDoubleExtra("bpm",120);
  try{String dir=getIntent().getStringExtra("takeDir");reopening=dir!=null;if(reopening){sessionDir=new File(dir);String meta=new String(java.nio.file.Files.readAllBytes(new File(sessionDir,"preset.json").toPath()),java.nio.charset.StandardCharsets.UTF_8);preset=StudioDSP.parse(meta);File settings=new File(sessionDir,"session.properties");if(settings.isFile()){Properties prop=new Properties();try(InputStream in=new FileInputStream(settings)){prop.load(in);}key=Integer.parseInt(prop.getProperty("key","0"));minor=Boolean.parseBoolean(prop.getProperty("minor","false"));bpm=Double.parseDouble(prop.getProperty("bpm","120"));preset=StudioDSP.valid(prop.getProperty("name",preset.name),StudioDSP.values(preset));}}else preset=StudioDSP.parse(getIntent().getStringExtra("preset"));String name=getIntent().getStringExtra("presetName");if(name!=null)preset=StudioDSP.valid(name,StudioDSP.values(preset));}catch(Exception e){super.finish();return;}
  ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);LinearLayout root=col();root.setPadding(dp(20),dp(14),dp(20),dp(24));scroll.addView(root);setContentView(scroll);
  add(root,button("‹  Voltar ao Preset Lab",this::back,false),0);add(root,text("BAND2 / STUDIO",12,MUTED,true),20);add(root,text("ZERO BLEED",30,Color.WHITE,true),4);add(root,text("Grave ouvindo o beat pelo alto-falante, sem retorno do microfone.",14,MUTED,false),8);
  LinearLayout card=col();card.setBackground(bg(PANEL));card.setPadding(dp(16),dp(16),dp(16),dp(16));add(root,card,16);
  add(card,text("PRESET ATIVO",11,MUTED,true),0);add(card,text(preset.name,18,Color.WHITE,true),4);
  waveform=new WaveformView(this);card.addView(waveform,new LinearLayout.LayoutParams(-1,dp(66)));
  status=text("Carregando instrumental…",14,ACCENT,true);add(card,status,8);timer=text("00:00",42,Color.WHITE,true);timer.setGravity(Gravity.CENTER);add(card,timer,12);
  level=text("MIC • —",12,MUTED,true);add(card,level,12);meter=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);meter.setMax(100);add(card,meter,4);
  monitor=slider(card,"Monitor do beat",45);
  add(card,text("Mantenha o celular parado. Ajuste o volume físico antes de começar. Fique em silêncio durante a calibração; cante quando o indicador mudar.",12,MUTED,false),8);
  start=button("Calibrar e gravar",this::begin,true);add(card,start,14);
  stop=button("Encerrar tomada",()->{if(capture!=null){capture.stop();stop.setEnabled(false);status.setText("Encerrando captura…");}},false);add(card,stop,8);
  result=col();result.setBackground(bg(PANEL));result.setPadding(dp(16),dp(16),dp(16),dp(16));add(root,result,16);
  add(result,text("Recuperação vocal",20,Color.WHITE,true),0);quality=text("Nenhuma tomada.",13,MUTED,false);add(result,quality,8);
  strength=slider(result,"Isolamento",85);
  add(result,button("Reprocessar isolamento",this::recover,false),8);
  add(result,button("Cancelar recuperação",()->{if(recoveryThread!=null){cancelRecovery=true;recoveryThread.interrupt();status.setText("Cancelando recuperação…");}},false),6);
  add(result,button("Ouvir voz captada (sem isolamento)",()->play("vocal-capturado-alinhado.wav"),false),8);
  add(result,button("Ouvir microfone bruto (com calibração)",()->play("microfone-original.wav"),false),6);
  add(result,button("Ouvir vocal isolado",()->play("vocal-isolado.wav"),false),6);
  add(result,button("Ouvir vocal com preset",()->play("vocal-preset.wav"),false),6);
  add(result,button("Ouvir mix",()->play("mix.wav"),false),6);
  export=button("Exportar tomada e faixas",this::export,true);add(result,export,12);
  apply=button("Usar vocal isolado no Preset Lab",this::useTake,false);add(result,apply,8);
  state(true,false);final String beatPath=reopening?new File(sessionDir,"instrumental.wav").getAbsolutePath():getIntent().getStringExtra("beatPath");
  worker.execute(()->{try{if(beatPath==null)throw new IOException("Instrumental ausente.");float[] audio=ZeroBleedCapture.read(new File(beatPath),AudioEngine.SR);
   if(audio.length<ZeroBleedDSP.CAL)throw new IOException("Importe um beat de pelo menos 2,5 segundos.");
   final ZeroBleedCapture.Take saved=reopening?new ZeroBleedCapture.Take(sessionDir,ZeroBleedCapture.wavRate(new File(sessionDir,"microfone-original.wav"))):null;
   runOnUiThread(()->{if(closing)return;beat=audio;waveform.setAudio(beat);take=saved;ready=saved!=null&&new File(saved.directory,"vocal-isolado.wav").isFile();status.setText(reopening?"Tomada salva — reescute ou exporte":"Pronto para calibrar");state(false,false);});
  }catch(Exception e){error(e);}});
 }
 void state(boolean b,boolean r){busy=b;recording=r;start.setEnabled(!reopening&&!b&&!r&&beat!=null);stop.setEnabled(r);monitor.setEnabled(!b&&!r);strength.setEnabled(!b&&!r);export.setEnabled(!b&&!r&&take!=null);apply.setEnabled(!reopening&&!b&&!r&&ready);result.setVisibility(take==null?View.GONE:View.VISIBLE);}
 void begin(){
  if(busy||recording||beat==null)return;
  if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},MIC);return;}
  stopPlayer();capture=new ZeroBleedCapture();final ZeroBleedCapture job=capture;final float gain=Math.max(.1f,monitor.getProgress()/100f);
  File dir=new File(new File(getFilesDir(),"zero-bleed"),UUID.randomUUID().toString());if(!dir.mkdirs()){status.setText("Não foi possível criar a tomada.");return;}
  sessionDir=dir;take=null;ready=false;state(true,true);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);status.setText("Calibrando — não cante ainda");timer.setText("00:00");
  worker.execute(()->{try{
   write(new File(dir,"instrumental.wav"),beat);try(Writer w=new FileWriter(new File(dir,"preset.json"))){w.write(StudioDSP.json(preset));}
   Properties props=new Properties();props.setProperty("name",preset.name);props.setProperty("key",String.valueOf(key));props.setProperty("minor",String.valueOf(minor));props.setProperty("bpm",String.valueOf(bpm));try(OutputStream out=new FileOutputStream(new File(dir,"session.properties"))){props.store(out,"BAND2");}
   String original=getIntent().getStringExtra("originalPath"),ext=getIntent().getStringExtra("originalExt");if(original!=null&&ext!=null&&ext.matches("[a-zA-Z0-9]{1,8}")){File f=new File(original);if(f.isFile()&&dir.getUsableSpace()>f.length()+100L*1024*1024){try(InputStream in=new FileInputStream(f);OutputStream out=new BufferedOutputStream(new FileOutputStream(new File(dir,"instrumental-original."+ext)))){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}}}
   ZeroBleedCapture.Take t=job.record(this,dir,beat,gain,(stage,elapsed,peak)->runOnUiThread(()->{if(closing||!recording)return;status.setText(stage);int seconds=(int)elapsed;timer.setText(String.format(Locale.US,"%02d:%02d",seconds/60,seconds%60));meter.setProgress(Math.round(peak*100));level.setText(String.format(Locale.US,"MIC • %.1f dBFS%s",20*Math.log10(Math.max(.00001,peak)),peak>.985?" • SATURANDO":""));}));
   runOnUiThread(()->{if(closing)return;take=t;state(false,false);getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);recover();});
  }catch(Exception|OutOfMemoryError e){error(e);}});
 }
 void recover(){
  if(busy||recording||take==null||beat==null)return;stopPlayer();final ZeroBleedCapture.Take t=take;final double amount=strength.getProgress()/100.0;
  state(true,false);status.setText("Recuperando vocal a partir da referência…");cancelRecovery=false;
  worker.execute(()->{recoveryThread=Thread.currentThread();try{if(cancelRecovery)throw new java.util.concurrent.CancellationException("Recuperação cancelada");
   float[] ref=ZeroBleedCapture.readResampled(t.reference,t.rate),mic=ZeroBleedCapture.readResampled(t.raw,t.rate);
   ZeroBleedDSP.Result r=ZeroBleedDSP.recover(ref,mic,beat.length,amount);
   float[] captured=new float[beat.length];int offset=ZeroBleedDSP.START+r.delay;int available=Math.min(captured.length,Math.max(0,mic.length-offset));available=Math.min(available,Math.max(0,ref.length-ZeroBleedDSP.START));if(available>0)System.arraycopy(mic,offset,captured,0,available);write(new File(t.directory,"vocal-capturado-alinhado.wav"),captured);ref=null;mic=null;captured=null;
   runOnUiThread(()->{if(!closing)status.setText("Aplicando preset ao vocal…");});
   int actual=Math.min(r.vocal.length,Math.max(0,available));float[] clean=actual==r.vocal.length?r.vocal:Arrays.copyOf(r.vocal,actual);AudioEngine.Analysis va=null;try{va=AudioEngine.analyze(clean);}catch(IllegalArgumentException ignored){}
   if(va!=null){va.root=key;va.minor=minor;}
   float[] treated=AudioEngine.process(va==null?clean:StudioDSP.tune(clean,va,.45),preset);if(cancelRecovery||Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Recuperação cancelada");float[] song=StudioDSP.mix(treated,beat,.85,.65);
   runOnUiThread(()->{if(!closing)status.setText("Salvando faixas recuperadas…");});
   write(new File(t.directory,"vocal-isolado.wav"),clean);write(new File(t.directory,"vocal-preset.wav"),treated);write(new File(t.directory,"mix.wav"),song);
   String summary=String.format(Locale.US,"Calibração: %.1f dB de redução no trecho silencioso\nAtraso estimado: %.1f ms\nCorrelação da referência: %.2f\nAmostras saturadas: %.2f%%\n%s",r.erle,1000.0*r.delay/AudioEngine.SR,r.correlation,r.clipped*100,r.reliable?"Filtro validado na calibração. Confira o resultado vocal pela escuta.":"Calibração insuficiente: subtração desativada para proteger sua voz. Grave novamente com o celular estável.");
   try(Writer w=new FileWriter(new File(t.directory,"diagnostico.txt"))){w.write(summary+"\nProcessamento offline, PCM final mono 22050 Hz; captação e referência "+t.rate+" Hz.\n");}
   runOnUiThread(()->{if(closing)return;ready=true;quality.setText(summary);status.setText(r.reliable?"Tomada recuperada — confira a escuta":"Tomada preservada — isolamento não validado");state(false,false);});
  }catch(Exception|OutOfMemoryError e){error(e);}finally{recoveryThread=null;Thread.interrupted();}});
 }
 void error(Throwable e){runOnUiThread(()->{if(closing)return;getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);if(take==null&&sessionDir!=null){File raw=new File(sessionDir,"microfone-original.wav");if(raw.isFile())try{take=new ZeroBleedCapture.Take(sessionDir,ZeroBleedCapture.wavRate(raw));}catch(Exception ignored){}}state(false,false);status.setText("Erro: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage())+(sessionDir==null?"":" • arquivos capturados preservados quando disponíveis"));});}
 void useTake(){if(!ready||take==null||busy)return;Intent i=new Intent();i.putExtra("isolatedPath",new File(take.directory,"vocal-isolado.wav").getAbsolutePath());i.putExtra("takeDir",take.directory.getAbsolutePath());setResult(RESULT_OK,i);finish();}
 static void write(File file,float[] x)throws IOException{try(OutputStream o=new BufferedOutputStream(new FileOutputStream(file))){AudioEngine.wav(o,x);}}
 void play(String name){if(busy||recording||take==null)return;File f=new File(take.directory,name);if(!f.isFile()){status.setText("Faixa ainda indisponível.");return;}stopPlayer();try{player=new MediaPlayer();player.setDataSource(f.getAbsolutePath());player.setOnPreparedListener(MediaPlayer::start);player.setOnCompletionListener(p->stopPlayer());player.setOnErrorListener((p,a,b)->{stopPlayer();status.setText("Falha de reprodução.");return true;});player.prepareAsync();}catch(Exception e){stopPlayer();status.setText("Erro: "+e.getMessage());}}
 void stopPlayer(){if(player!=null){try{player.release();}catch(Exception ignored){}player=null;}}
 void export(){if(take==null||busy)return;startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"BAND2-ZERO-BLEED.zip"),EXPORT);}
 @Override protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(req!=EXPORT||res!=RESULT_OK||data==null||data.getData()==null||take==null)return;final Uri uri=data.getData();final File dir=take.directory;state(true,false);worker.execute(()->{try{OutputStream out=getContentResolver().openOutputStream(uri,"w");if(out==null)throw new IOException("Destino indisponível.");try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(out))){File[] files=dir.listFiles();if(files==null)throw new IOException("Tomada ausente.");byte[] b=new byte[65536];for(File f:files)if(f.isFile()){zip.putNextEntry(new ZipEntry(f.getName()));try(InputStream in=new FileInputStream(f)){int n;while((n=in.read(b))!=-1)zip.write(b,0,n);}zip.closeEntry();}}runOnUiThread(()->{if(!closing){state(false,false);status.setText("Tomada exportada.");}});}catch(Exception e){error(e);}});}
 @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==MIC&&g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED)begin();else if(r==MIC)status.setText("Permita o microfone para gravar.");}
 void back(){if(recording||busy){status.setText("Encerre a operação antes de voltar.");return;}finish();}
 @Override public void onBackPressed(){back();}
 @Override protected void onStop(){super.onStop();if(recording&&capture!=null)capture.stop();stopPlayer();}
 @Override protected void onDestroy(){closing=true;cancelRecovery=true;if(recoveryThread!=null)recoveryThread.interrupt();if(capture!=null)capture.abort();stopPlayer();worker.shutdown();super.onDestroy();}
}
