package io.lensfix.app;

import android.content.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.Surface;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.concurrent.CancellationException;
import java.util.function.*;

final class Video {
    interface Frame { boolean onFrame(long pts) throws Exception; }
    static void check(BooleanSupplier stop) {
        if(stop.getAsBoolean()) throw new CancellationException();
    }
    static void decode(Clip clip,Projection gl,long start,BooleanSupplier stop,Frame handle) throws Exception {
        MediaExtractor ex=null;
        MediaCodec codec=MediaCodec.createDecoderByType(clip.format.getString(MediaFormat.KEY_MIME));
        try {
            int frame=0;
            if(clip.raw==null) {
                ex=clip.extractor(); ex.selectTrack(clip.track);
                ex.seekTo(start,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            } else frame=clip.raw.seek((int)(start/40000));
            MediaFormat format=new MediaFormat(clip.format);
            for(String key:new String[]{"csd-0","csd-1","csd-2"})
                if(format.containsKey(key)) format.setByteBuffer(key,format.getByteBuffer(key).duplicate());
            codec.configure(format,gl.input,null,0); codec.start();
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            boolean sentEnd=false;
            long last=SystemClock.elapsedRealtime();
            while(true) {
                check(stop);
                if(!sentEnd) {
                    int n=codec.dequeueInputBuffer(1000);
                    if(n>=0) {
                        ByteBuffer data=codec.getInputBuffer(n);
                        int bytes=-1; long pts=0;
                        if(ex!=null) {
                            bytes=ex.readSampleData(data,0);
                            if(bytes>=0){pts=ex.getSampleTime(); ex.advance();}
                        } else if(frame<clip.raw.count()) {
                            clip.raw.sample(frame,data); bytes=data.position(); pts=frame*40000L; frame++;
                        }
                        sentEnd=bytes<0;
                        codec.queueInputBuffer(n,0,Math.max(0,bytes),pts,sentEnd?MediaCodec.BUFFER_FLAG_END_OF_STREAM:0);
                        last=SystemClock.elapsedRealtime();
                    }
                }
                int n=codec.dequeueOutputBuffer(info,sentEnd?10000:2000);
                if(n>=0) {
                    boolean end=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                    boolean draw=(info.size>0||!end) && (info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0 &&
                        info.presentationTimeUs+Math.round(500000/clip.fps)>=start;
                    codec.releaseOutputBuffer(n,draw);
                    if(draw) {
                        gl.receive(); check(stop);
                        if(!handle.onFrame(info.presentationTimeUs)) return;
                    }
                    if(end) return;
                    last=SystemClock.elapsedRealtime();
                }
                if(SystemClock.elapsedRealtime()-last>15000) throw new IOException("视频解码超时");
            }
        } finally {
            codec.release(); if(ex!=null) ex.release();
        }
    }

    private static final class Writer implements AutoCloseable {
        final MediaMuxer mux;
        MediaCodec encoder;
        Surface output;
        MediaExtractor sound;
        int audio=-1,video=-1,frames,audioPackets;
        final MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        final ByteBuffer buffer=ByteBuffer.allocateDirect(1024*1024);
        Writer(File file,Clip clip,Tune tune) throws IOException {
            mux=new MediaMuxer(file.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            try {
                if(clip.hasAudio) {
                    sound=clip.extractor();
                    int index=Clip.find(sound,"audio/");
                    MediaFormat af=sound.getTrackFormat(index);
                    if(!"audio/mp4a-latm".equals(af.getString(MediaFormat.KEY_MIME)))
                        throw new IOException("此音轨不是 AAC，请先转换音频格式");
                    sound.selectTrack(index); audio=mux.addTrack(af);
                }
                MediaFormat fmt=MediaFormat.createVideoFormat("video/avc",tune.width(),tune.height());
                fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                fmt.setInteger(MediaFormat.KEY_FRAME_RATE,(int)Math.round(clip.fps));
                fmt.setInteger(MediaFormat.KEY_BIT_RATE,tune.view==4?12000000:4000000);
                fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);
                fmt.setInteger(MediaFormat.KEY_MAX_B_FRAMES,0);
                encoder=MediaCodec.createEncoderByType("video/avc");
                encoder.configure(fmt,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
                output=encoder.createInputSurface(); encoder.start();
            } catch(Exception e) {close(); throw e;}
        }
        void audioUntil(long pts,BooleanSupplier stop) {
            if(sound==null)return;
            MediaCodec.BufferInfo packet=new MediaCodec.BufferInfo();
            // AAC encoder priming can have negative timestamps. Only the track
            // index identifies EOF. Skip preroll, preserving the media timeline.
            while(sound.getSampleTrackIndex()>=0 && sound.getSampleTime()<=pts) {
                check(stop);
                if(sound.getSampleTime()<0){sound.advance();continue;}
                buffer.clear(); int size=sound.readSampleData(buffer,0);
                if(size<=0)break;
                packet.set(0,size,sound.getSampleTime(),MediaCodec.BUFFER_FLAG_KEY_FRAME);
                mux.writeSampleData(audio,buffer,packet); audioPackets++;
                sound.advance();
            }
        }
        void drain(boolean finish,BooleanSupplier stop) throws Exception {
            if(finish) encoder.signalEndOfInputStream();
            long last=SystemClock.elapsedRealtime();
            while(true) {
                check(stop);
                int n=encoder.dequeueOutputBuffer(info,finish?10000:0);
                if(n==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    video=mux.addTrack(encoder.getOutputFormat()); mux.start();
                } else if(n>=0) {
                    if(info.size>0 && (info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0) {
                        mux.writeSampleData(video,encoder.getOutputBuffer(n),info); frames++;
                        audioUntil(info.presentationTimeUs,stop);
                    }
                    encoder.releaseOutputBuffer(n,false);
                    last=SystemClock.elapsedRealtime();
                    if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)break;
                } else if(!finish) return;
                if(SystemClock.elapsedRealtime()-last>15000)throw new IOException("视频编码超时");
            }
            if(finish) {
                if(frames==0)throw new IOException("未能生成视频帧");
                audioUntil(Long.MAX_VALUE,stop);
                if(sound!=null && audioPackets==0)throw new IOException("未能读取 AAC 音轨");
                mux.stop();
            }
        }
        public void close() {
            if(encoder!=null)encoder.release();
            if(output!=null)output.release();
            if(sound!=null)sound.release();
            try{mux.release();}catch(Exception ignored){}
        }
    }
    static void encode(Clip clip,Tune t,File out,BooleanSupplier stop,IntConsumer progress) throws Exception {
        check(stop);
        try(Writer writer=new Writer(out,clip,t); Projection gl=new Projection(writer.output)) {
            int[] sent={0}, percent={-1};
            decode(clip,gl,0,stop,pts->{
                writer.drain(false,stop);
                gl.show(t,false,1,0,0,pts); sent[0]++;
                int value=(int)Math.min(99,100*pts/clip.duration);
                if(value!=percent[0]) {progress.accept(value);percent[0]=value;}
                return true;
            });
            writer.drain(true,stop);
            if(writer.frames!=sent[0] || (clip.raw!=null && writer.frames!=clip.raw.count()))
                throw new IOException("输出帧数不一致，请检查录像");
        }
        check(stop);
    }
    static Uri save(Context context,Clip clip,Tune t,BooleanSupplier stop,IntConsumer progress) throws Exception {
        File tmp=File.createTempFile("lensfix-",".mp4",context.getCacheDir());
        ContentResolver cr=context.getContentResolver();
        Uri row=null;
        try {
            encode(clip,t,tmp,stop,progress);
            ContentValues values=new ContentValues();
            String base=clip.name.replaceFirst("\\.[^.]*$","").replaceAll("[/\\\\:*?\"<>|]","_");
            values.put(MediaStore.Video.Media.DISPLAY_NAME,base+"_"+Tune.NAMES[t.view]+".mp4");
            values.put(MediaStore.Video.Media.RELATIVE_PATH,Environment.DIRECTORY_MOVIES+"/LensFix");
            values.put(MediaStore.Video.Media.MIME_TYPE,"video/mp4");
            values.put(MediaStore.Video.Media.IS_PENDING,1);
            row=cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,values);
            if(row==null)throw new IOException("相册创建文件失败");
            try(OutputStream out=cr.openOutputStream(row); InputStream in=new FileInputStream(tmp)) {
                if(out==null)throw new IOException("相册无法写入");
                byte[] buf=new byte[512*1024]; int n;
                while((n=in.read(buf))!=-1){check(stop);out.write(buf,0,n);}
            }
            check(stop);
            values.clear(); values.put(MediaStore.Video.Media.IS_PENDING,0);
            if(cr.update(row,values,null,null)!=1)throw new IOException("保存失败");
            Uri complete=row; row=null; return complete;
        } finally {
            tmp.delete();
            if(row!=null) cr.delete(row,null,null);
        }
    }
}
