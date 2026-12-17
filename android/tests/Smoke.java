package io.lensfix.app;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.util.Log;
import java.io.*;
import java.util.*;

public final class Smoke extends Instrumentation {
    @Override public void onCreate(Bundle options){super.onCreate(options);start();}
    private static void require(boolean ok,String message){
        if(!ok)throw new AssertionError(message);
    }
    private void verify(Context c,Uri result,Tune t,boolean audio)throws Exception{
        MediaExtractor ex=new MediaExtractor();
        try {
            ex.setDataSource(c,result,null);
            int v=Clip.find(ex,"video/"),a=Clip.find(ex,"audio/");
            require(v>=0&&(a>=0)==audio,"Wrong tracks: video="+v+" audio="+a+" AAC expected="+audio);
            MediaFormat fmt=ex.getTrackFormat(v);
            require(fmt.getInteger("width")==t.width()&&fmt.getInteger("height")==t.height(),"Wrong dimensions");
            ex.selectTrack(v); int count=0;
            while(ex.getSampleTime()>=0){count++;ex.advance();}
            require(count==25,"Frame count "+count);
            if(audio){
                ex.unselectTrack(v);ex.selectTrack(a);ex.seekTo(0,MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                int packets=0;
                while(ex.getSampleTrackIndex()>=0 && ex.getSampleSize()>0){packets++;ex.advance();}
                require(packets>=43&&packets<=45,"AAC samples "+packets);
            }
        } finally {ex.release();}
        MediaMetadataRetriever reader=new MediaMetadataRetriever();
        try {
            reader.setDataSource(c,result);
            Bitmap b=reader.getFrameAtTime(0);
            require(b!=null,"Cannot decode saved MP4");
            int p=b.getPixel(b.getWidth()/4,b.getHeight()/4);
            require(Color.green(p)>70,"Black image");
            if(t.view==4){
                int q=b.getPixel(b.getWidth()*3/4,b.getHeight()*3/4);
                require(Color.red(q)>Color.green(q)+60,"Wrong quadrant orientation");
            }
        } finally { reader.release(); }
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        try {
            Context c=getTargetContext();
            ArrayList<Uri> list=new ArrayList<>();
            for(String name:new String[]{"grid.h264","grid.mp4"}){
                File f=new File(c.getCacheDir(),name);
                try(InputStream in=c.getAssets().open(name);OutputStream out=new FileOutputStream(f)){
                    byte[] buf=new byte[8192]; int n;
                    while((n=in.read(buf))!=-1)out.write(buf,0,n);
                }
                list.add(Uri.fromFile(f));
                try(Clip clip=Clip.load(c,Uri.fromFile(f),()->false)){
                    Tune t=new Tune();
                    boolean raw=name.endsWith("264");
                    require(raw==(clip.raw!=null)&&clip.w==1920&&clip.h==1536,"Bad import");
                    t.view=raw?0:4;
                    Uri saved=Video.save(c,clip,t,()->false,p->{});
                    try{verify(c,saved,t,!raw);}finally{c.getContentResolver().delete(saved,null,null);}
                }
            }
            MainActivity ui=(MainActivity)startActivitySync(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            runOnMainSync(()->ui.importClips(list));
            SystemClock.sleep(3500);
            Bitmap shot=getUiAutomation().takeScreenshot();
            try(OutputStream out=new FileOutputStream(new File(c.getExternalFilesDir(null),"preview.png"))){
                shot.compress(Bitmap.CompressFormat.PNG,100,out);
            }
            result.putString("stream","LENSFIX_OK raw AVC, MP4, AAC, 25 frames, GPU, gallery, preview");
            finish(Activity.RESULT_OK,result);
        } catch(Throwable e){
            result.putString("stream",Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,result);
        }
    }
}
