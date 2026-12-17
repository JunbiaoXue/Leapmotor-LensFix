package io.lensfix.app;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.ArrayList;

// Index Annex B access units once. Frame data stays on disk for seeking.
final class AnnexB {
    final ArrayList<Integer> offsets = new ArrayList<>();
    final ArrayList<Integer> sync = new ArrayList<>();
    byte[] sps, pps;
    int width, height, largest, levelByte;
    private int last = -1, header;
    private boolean picture;
    private final FileChannel channel;
    AnnexB(FileChannel channel) throws IOException {
        this.channel = channel;
        long length = channel.size();
        if (length > Integer.MAX_VALUE - 16) throw new IOException("单段裸流需小于 2 GB");
        ByteBuffer chunk = ByteBuffer.allocate(512*1024);
        int pos=0, zeros=0;
        while (pos<length) {
            chunk.clear();
            int size=channel.read(chunk,pos);
            if (size<=0) throw new EOFException();
            byte[] buf=chunk.array();
            for (int i=0;i<size;i++,pos++) {
                if (buf[i]==0) { zeros++; continue; }
                if (buf[i]==1 && zeros>=2) {
                    int start=pos-Math.min(3,zeros);
                    accept(start);
                    last=start; header=pos+1;
                }
                zeros=0;
            }
        }
        accept(pos);
        if (picture) offsets.add(pos);
        if (offsets.size()<2 || sync.isEmpty() || sync.get(0)!=0 || sps==null || pps==null)
            throw new IOException("不是完整的零跑 H.264 录像");
        for (int i=0;i<count();i++) largest=Math.max(largest, offsets.get(i+1)-offsets.get(i));
        if (largest>16*1024*1024) throw new IOException("帧数据过大");
        dimensions();
    }
    int count() { return offsets.size()-1; }
    int seek(int target) {
        int n=0;
        for (int i:sync) { if (i>target) break; n=i; }
        return n;
    }
    private void accept(int end) throws IOException {
        if (last<0 || end-header<2) return;
        ByteBuffer head=ByteBuffer.allocate(2); read(head,header);
        int type=head.get(0)&31;
        boolean slice=type==1 || type==5;
        boolean first=slice && (head.get(1)&128)!=0;
        if (picture && (first || type==6 || type==7 || type==8 || type==9)) {
            offsets.add(last); picture=false;
        }
        if ((type==7 && sps==null) || (type==8 && pps==null)) {
            if (end-header>65536) throw new IOException("参数集无效");
            ByteBuffer data=ByteBuffer.allocate(4+end-header);
            data.putInt(1); read(data,header);
            if(type==7) sps=data.array(); else pps=data.array();
        }
        if (slice && !picture) {
            if (offsets.isEmpty()) offsets.add(0);
            if (type==5) sync.add(offsets.size()-1);
            picture=true;
        }
    }
    void read(ByteBuffer out, int at) throws IOException {
        while (out.hasRemaining()) {
            int n=channel.read(out,at);
            if(n<=0) throw new EOFException();
            at+=n;
        }
    }
    // Some recorders declare level 6.0 for 1920x1536p25 Main profile.
    // Level 5.0 covers that stream. Change only the decoder's private copy.
    void sample(int frame, ByteBuffer dst) throws IOException {
        int start=offsets.get(frame), len=offsets.get(frame+1)-start;
        if (len>dst.capacity()) throw new IOException("解码器输入缓冲区不足");
        dst.clear(); dst.limit(len); read(dst,start);
        if (levelByte!=0) {
            for(int j=0;j+6<len;j++) {
                if (dst.get(j)==0 && dst.get(j+1)==0 && dst.get(j+2)==1) {
                    int type=dst.get(j+3)&31;
                    if(type==1 || type==5) break;
                    if(type==7) dst.put(j+6,(byte)levelByte);
                }
            }
        }
    }
    private static final class Bits {
        final byte[] bytes;
        int at;
        Bits(byte[] buf) {
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            for (int i=5;i<buf.length;i++) {
                if(i>6 && buf[i]==3 && buf[i-1]==0 && buf[i-2]==0) continue;
                data.write(buf[i]);
            }
            bytes=data.toByteArray();
        }
        int take(int n) throws IOException {
            int v=0;
            while(n-->0) {
                if(at>=bytes.length*8) throw new IOException("SPS 不完整");
                v=(v<<1)|((bytes[at/8]>>(7-at%8))&1); at++;
            }
            return v;
        }
        int ue() throws IOException {
            int n=0;
            while(take(1)==0) if(++n>23) throw new IOException("SPS 数据错误");
            return (1<<n)-1+take(n);
        }
    }
    private void dimensions() throws IOException {
        Bits b=new Bits(sps);
        int profile=b.take(8); b.take(8); int level=b.take(8); b.ue();
        if (profile!=66 && profile!=77 && profile!=88) {
            if (b.ue()!=1) throw new IOException("仅支持 4:2:0 裸流");
            b.ue(); b.ue(); b.take(1);
            if (b.take(1)!=0) throw new IOException("不支持自定义量化表");
        }
        b.ue(); int order=b.ue();
        if (order==0) b.ue();
        if (order==1) {
            b.take(1); b.ue(); b.ue(); int n=b.ue();
            if(n>255) throw new IOException("帧顺序无效");
            while(n-->0) b.ue();
        }
        int refs=b.ue(); b.take(1);
        width=16*(b.ue()+1); height=16*(b.ue()+1);
        int field=2-b.take(1); height*=field;
        if(field==2) b.take(1);
        b.take(1);
        if(b.take(1)!=0) {
            width-=2*(b.ue()+b.ue()); height-=2*field*(b.ue()+b.ue());
        }
        if (profile==77 && level==60 && width==1920 && height==1536 && refs<=6) {
            levelByte=50; sps[7]=50;
        }
    }
}
