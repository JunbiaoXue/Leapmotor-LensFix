package io.lensfix.app;

import android.content.*;
import android.database.Cursor;
import android.media.*;
import android.net.Uri;
import android.provider.OpenableColumns;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

final class Clip implements AutoCloseable {
    final File file;
    final String name;
    final MediaFormat format;
    final int w,h;
    final long duration;
    final double fps;
    final AnnexB raw;
    final RandomAccessFile data;
    final boolean hasAudio;
    int track;
    static String title(Context context, Uri uri) {
        if("file".equals(uri.getScheme())&&uri.getLastPathSegment()!=null)return uri.getLastPathSegment();
        try (Cursor c=context.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)) {
            if (c!=null && c.moveToFirst() && c.getString(0)!=null) return c.getString(0);
        } catch(Exception ignored) {}
        return "录像";
    }
    static Clip load(Context c,Uri uri,BooleanSupplier cancel) throws IOException {
        String title=title(c,uri);
        File cache=File.createTempFile("lensfix-",".video",c.getCacheDir());
        try {
            try(InputStream in=c.getContentResolver().openInputStream(uri); OutputStream out=new FileOutputStream(cache)) {
                if(in==null) throw new IOException("无法打开录像");
                byte[] buf=new byte[512*1024]; int n;
                while((n=in.read(buf))!=-1) {
                    if(cancel.getAsBoolean()) throw new CancellationException();
                    out.write(buf,0,n);
                }
            }
            return new Clip(cache,title);
        } catch(Exception e) { cache.delete(); throw e; }
    }
    Clip(File f,String title) throws IOException {
        file=f; name=title;
        data=new RandomAccessFile(f,"r");
        try {
            int magic=data.readInt();
            if(magic==1 || (magic>>>8)==1 || name.toLowerCase(java.util.Locale.ROOT).matches(".*\\.h?264$")) {
                raw=new AnnexB(data.getChannel());
                w=raw.width; h=raw.height; fps=25; duration=raw.count()*40000L; hasAudio=false;
                format=MediaFormat.createVideoFormat("video/avc",w,h);
                format.setInteger(MediaFormat.KEY_FRAME_RATE,25);
                format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,Math.max(raw.largest+4096,1024*1024));
                format.setByteBuffer("csd-0",ByteBuffer.wrap(raw.sps));
                format.setByteBuffer("csd-1",ByteBuffer.wrap(raw.pps));
            } else {
                raw=null;
                MediaExtractor ex=extractor();
                try {
                    track=find(ex,"video/");
                    if(track<0) throw new IOException("没有视频轨道");
                    format=ex.getTrackFormat(track);
                    w=format.getInteger(MediaFormat.KEY_WIDTH); h=format.getInteger(MediaFormat.KEY_HEIGHT);
                    duration=format.getLong(MediaFormat.KEY_DURATION);
                    fps=format.containsKey(MediaFormat.KEY_FRAME_RATE)?format.getInteger(MediaFormat.KEY_FRAME_RATE):25;
                    hasAudio=find(ex,"audio/")>=0;
                } finally {ex.release();}
            }
            if(w<480||w>4096||h!=w*4/5||w%5!=0||duration<=0||fps<1||fps>120)
                throw new IOException("请选择 5:4 四路录像，例如 1920 × 1536");
        } catch(Exception e) { data.close(); throw e; }
    }
    long end(){return Math.max(0,duration-Math.round(1e6/fps));}
    static int find(MediaExtractor ex,String type) {
        for(int i=0;i<ex.getTrackCount();i++) {
            String mime=ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if(mime!=null && mime.startsWith(type)) return i;
        }
        return -1;
    }
    MediaExtractor extractor() throws IOException {
        MediaExtractor ex=new MediaExtractor();
        try { ex.setDataSource(file.getAbsolutePath()); return ex; }
        catch(Exception e) { ex.release(); throw e; }
    }
    public void close() {
        try {data.close();} catch(IOException ignored) {}
        file.delete();
    }
}
