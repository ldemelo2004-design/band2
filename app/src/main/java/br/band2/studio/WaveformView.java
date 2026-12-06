package br.band2.studio;
import android.content.Context;
import android.graphics.*;
import android.view.View;
final class WaveformView extends View {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);private float[] bins=new float[0];
    WaveformView(Context c){super(c);setContentDescription("Forma de onda do áudio");}
    void setAudio(float[] x){bins=new float[128];for(int i=0;i<bins.length;i++){int start=(int)((long)i*x.length/bins.length),end=(int)((long)(i+1)*x.length/bins.length);float peak=0;for(int j=start;j<end;j++)peak=Math.max(peak,Math.abs(x[j]));bins[i]=peak;}invalidate();}
    @Override protected void onDraw(Canvas c){super.onDraw(c);float cy=getHeight()/2f;p.setColor(0xff51476b);c.drawLine(0,cy,getWidth(),cy,p);if(bins.length==0)return;p.setColor(0xffb39bff);p.setStrokeWidth(Math.max(1,getWidth()/(float)bins.length*.65f));for(int i=0;i<bins.length;i++){float x=(i+.5f)*getWidth()/bins.length,h=Math.max(1,bins[i]*cy*.94f);c.drawLine(x,cy-h,x,cy+h,p);}}
}
