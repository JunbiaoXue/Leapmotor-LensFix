package io.lensfix.app;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public final class MainActivity extends Activity implements TextureView.SurfaceTextureListener {
    static final int INK=0xff101519,PANEL=0xff1a2229,CHIP=0xff29353e,MINT=0xff46e1be,WHITE=0xfff1f6f6,MUTED=0xffabbac2;
    private final ArrayList<Uri> items=new ArrayList<>();
    private final ArrayList<String> titles=new ArrayList<>();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicInteger revision=new AtomicInteger();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Tune tune=new Tune();
    private SharedPreferences prefs;
    private LinearLayout root,header,options,footer;
    private FrameLayout preview;
    private TextureView texture;
    private ScrollView settings;
    private TextView pick,file,tag,empty,play,time,info,compare,full,save,all,status,detail,open;
    private final TextView[] cameras=new TextView[5], presets=new TextView[3], labels=new TextView[5];
    private final SeekBar[] sliders=new SeekBar[5];
    private SeekBar timeline;
    private ProgressBar bar;
    private int index;
    private long position;
    private float scale=1,dx,dy;
    private boolean comparing,playing,customFull,ready;
    private volatile boolean busy,dead,cancel;
    private volatile Clip clip;
    private Uri result;
    // Accessed by the single media worker only.
    private Projection screen;
    private Surface output;
    private long shown=-1;
    private static final int[] ANGLES={114,96,78};

    private int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private LinearLayout row(boolean vertical){
        LinearLayout l=new LinearLayout(this);l.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);return l;
    }
    private void add(LinearLayout box,View child,int width,int height,float weight) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(width>0?dp(width):width,height>0?dp(height):height,weight);
        box.addView(child,lp);
    }
    private void space(LinearLayout box,int value){add(box,new View(this),value,value,0);}
    private TextView text(String value,int size,int color) {
        TextView v=new TextView(this); v.setText(value);v.setTextSize(size);v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL);v.setIncludeFontPadding(false);return v;
    }
    private void fill(TextView v,int color){
        GradientDrawable bg=new GradientDrawable();bg.setCornerRadius(dp(10));bg.setColor(color);v.setBackground(bg);
        v.setTextColor(color==MINT?INK:WHITE);
    }
    private TextView button(String name,View.OnClickListener tap){
        TextView v=text(name,14,WHITE); v.setGravity(Gravity.CENTER);v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(dp(5),0,dp(5),0); v.setOnClickListener(tap); v.setFocusable(true);
        fill(v,CHIP);return v;
    }
    private void post(Runnable action){ handler.post(()->{if(!dead)action.run();}); }
    private void note(String message){ status.setText(message); }
    private static String reason(Throwable t){
        if(t instanceof android.media.MediaCodec.CodecException) return "设备编解码器不支持此录像或分辨率，请尝试单路导出";
        return t.getMessage()==null?"无法处理此录像，请检查文件格式和存储空间":t.getMessage();
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        worker.execute(()->{
            // Clean up only stale work files left by a killed process.
            java.io.File[] files=getCacheDir().listFiles();
            long cutoff=System.currentTimeMillis()-86400000L;
            if(files!=null) for(java.io.File f:files)
                if(f.getName().matches("lensfix-[0-9]+[.](video|mp4)")&&f.lastModified()<cutoff)f.delete();
        });
        prefs=getSharedPreferences("lens",MODE_PRIVATE);
        tune.view=prefs.getInt("view",0);
        for(int i=0;i<5;i++) tune.values[i]=prefs.getInt("v"+i,tune.values[i]);
        root=row(true);root.setBackgroundColor(INK);
        root.setOnApplyWindowInsetsListener((v,in)->{
            v.setPadding(in.getSystemWindowInsetLeft(),in.getSystemWindowInsetTop(),in.getSystemWindowInsetRight(),in.getSystemWindowInsetBottom());
            return in;
        });
        header=row(false);header.setPadding(dp(12),0,dp(14),0);add(root,header,-1,59,0);
        ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.lensfix);add(header,logo,42,42,0);
        space(header,6);TextView title=text("零跑镜头矫正",18,WHITE);title.setTypeface(Typeface.DEFAULT_BOLD);add(header,title,0,-1,1);
        pick=button("＋ 导入录像",v->pick());fill(pick,MINT);add(header,pick,100,38,0);
        file=text("   本机处理   /   支持多选",13,MUTED); file.setSingleLine(true);file.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        file.setPadding(dp(12),0,dp(16),0);file.setOnClickListener(v->chooseClip());add(root,file,-1,37,0);
        preview=new FrameLayout(this);preview.setBackgroundColor(Color.BLACK);add(root,preview,-1,205,0);
        texture=new TextureView(this);texture.setSurfaceTextureListener(this);preview.addView(texture,-1,-1);
        empty=text("选择四路行车录像\n\n.h264  ·  .mp4  ·  .mov  ·  .264",15,MUTED);
        empty.setGravity(Gravity.CENTER);empty.setBackgroundColor(0xff111a20);empty.setOnClickListener(v->pick());preview.addView(empty,-1,-1);
        tag=text("",12,WHITE);tag.setPadding(dp(10),dp(5),dp(10),dp(5));tag.setBackgroundColor(0x99000000);
        preview.addView(tag,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.START));tag.setVisibility(View.GONE);
        installGestures();
        LinearLayout transport=row(false);transport.setPadding(dp(10),0,dp(10),0);add(root,transport,-1,52,0);
        play=button("▶",v->toggle());fill(play,MINT);add(transport,play,37,35,0);
        timeline=new SeekBar(this);timeline.setMax(10000);add(transport,timeline,0,42,1);
        timeline.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int p,boolean user){
                if(user&&clip!=null&&!busy){position=Math.round(clip.end()*p/10000.);pause();clock();refresh(90);}
            }
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){refresh(0);}
        });
        time=text("00:00 / 00:00",11,WHITE);add(transport,time,-2,-1,0); space(transport,9);
        compare=button("对比",v->{comparing=!comparing;scale=1;dx=dy=0;redraw();}); add(transport,compare,45,35,0);
        space(transport,6); full=button("全屏",v->{customFull=!customFull;layout();});add(transport,full,48,35,0);
        settings=new ScrollView(this); settings.setBackgroundColor(PANEL); add(root,settings,-1,0,1);
        options=row(true);options.setPadding(dp(13),dp(13),dp(13),dp(12));settings.addView(options);
        LinearLayout views=row(false);add(options,views,-1,41,0);
        for(int i=0;i<5;i++){
            final int n=i;
            if(i>0)space(views,5);
            cameras[i]=button(Tune.NAMES[i],v->{tune.view=n;scale=1;dx=dy=0;redraw();});add(views,cameras[i],0,-1,1);
        }
        space(options,12); LinearLayout modes=row(false);add(options,modes,-1,41,0);
        for(int i=0;i<3;i++){
            final int n=i;
            if(i>0)space(modes,6);
            presets[i]=button(new String[]{"广角","均衡","标准"}[i],v->{tune.values=new int[]{ANGLES[n],100,0,1,0};redraw();});
            add(modes,presets[i],0,-1,1);
        }
        info=text("",12,MUTED);add(options,info,-1,38,0);
        detail=button("微调镜头  ﹀",v->{
            boolean hidden=sliders[0].getVisibility()==View.GONE;
            for(int i=0;i<5;i++){sliders[i].setVisibility(hidden?View.VISIBLE:View.GONE);labels[i].setVisibility(hidden?View.VISIBLE:View.GONE);}
            detail.setText(hidden?"收起微调  ︿":"微调镜头  ﹀");
        });add(options,detail,-1,37,0);
        for(int i=0;i<5;i++){
            final int n=i; labels[i]=text("",13,WHITE);add(options,labels[i],-1,33,0);
            SeekBar slider=new SeekBar(this);sliders[i]=slider;add(options,slider,-1,34,0);
            slider.setMax(Tune.MAX[i]-Tune.MIN[i]);
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onProgressChanged(SeekBar bar,int p,boolean user){if(user){tune.values[n]=Tune.MIN[n]+p;redraw();}}
                public void onStartTrackingTouch(SeekBar b){}
                public void onStopTrackingTouch(SeekBar b){}
            });
            labels[i].setVisibility(View.GONE);slider.setVisibility(View.GONE);
        }
        TextView help=text("双指缩放预览，双击复位。导出时会裁掉部分边缘叠字，请保留原片。",12,MUTED);
        help.setPadding(0,dp(14),0,dp(10));add(options,help,-1,-2,0);
        footer=row(true);footer.setPadding(dp(14),dp(7),dp(14),dp(12));add(root,footer,-1,-2,0);
        status=text("从手机或 OTG 存储卡选择录像",12,MUTED);status.setMaxLines(3);status.setPadding(0,dp(4),0,dp(8));add(footer,status,-1,-2,0);
        bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setVisibility(View.GONE);add(footer,bar,-1,9,0);
        LinearLayout actions=row(false);add(footer,actions,-1,46,0);
        open=button("查看",v->viewResult());open.setVisibility(View.GONE);add(actions,open,55,-1,0);space(actions,4);
        all=button("导出全部",v->export(true));add(actions,all,0,-1,1);space(actions,8);
        save=button("保存到相册",v->{if(busy){cancel=true;note("正在取消…");}else export(false);});fill(save,MINT);add(actions,save,0,-1,1.4f);
        setContentView(root); layout(); redraw(); controls();
    }
    private void layout(){
        boolean wide=getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE;
        boolean large=wide||customFull;
        if(busy)large=false;
        int visibility=large?View.GONE:View.VISIBLE;
        header.setVisibility(visibility);file.setVisibility(visibility);
        settings.setVisibility(large||busy?View.GONE:View.VISIBLE);footer.setVisibility(visibility);
        full.setText(large?"退出":"全屏");
        full.setOnClickListener(v->{
            if(wide) {setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);customFull=false;}
            else {customFull=!customFull;layout();}
        });
        int h=Math.min(getResources().getDisplayMetrics().widthPixels*9/16,getResources().getDisplayMetrics().heightPixels/3);
        preview.setLayoutParams(new LinearLayout.LayoutParams(-1,(large||busy)?0:h,(large||busy)?1:0));
    }
    @Override public void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config); layout();
        if(config.orientation==Configuration.ORIENTATION_PORTRAIT) setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }
    private void installGestures(){
        ScaleGestureDetector pinch=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector g){
                scale=Math.max(1,Math.min(4,scale*g.getScaleFactor())); pan(0,0);return true;
            }
        });
        GestureDetector gestures=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(android.view.MotionEvent e){return true;}
            @Override public boolean onDoubleTap(android.view.MotionEvent e){scale=1;pan(0,0);return true;}
            @Override public boolean onScroll(android.view.MotionEvent a,android.view.MotionEvent b,float x,float y){
                if(!pinch.isInProgress()&&scale>1)pan(x/texture.getWidth()/scale,y/texture.getHeight()/scale);
                return true;
            }
            @Override public boolean onFling(android.view.MotionEvent a,android.view.MotionEvent b,float x,float y){
                if(scale==1 && Math.abs(x)>Math.abs(y)*1.5 && Math.abs(x)>500&&!busy) {
                    tune.view=(tune.view+(x<0?1:4))%5;redraw();
                }
                return true;
            }
        });
        texture.setOnTouchListener((v,e)->{if(!busy){pinch.onTouchEvent(e);gestures.onTouchEvent(e);}return true;});
    }
    private void pan(float x,float y){
        float lim=.5f-.5f/scale;
        dx=Math.min(lim,Math.max(-lim,dx+x));dy=Math.min(lim,Math.max(-lim,dy+y));
        refresh(20);
    }
    private void redraw(){
        fill(compare,comparing?MINT:CHIP);
        tag.setText(comparing?"左 原片    /    右 矫正 · "+Tune.NAMES[tune.view]:"矫正 · "+Tune.NAMES[tune.view]);
        SharedPreferences.Editor edit=prefs.edit().putInt("view",tune.view);
        for(int i=0;i<5;i++){
            fill(cameras[i],tune.view==i?MINT:CHIP);
            if(i<3)fill(presets[i],tune.values[0]==ANGLES[i]?MINT:CHIP);
            sliders[i].setProgress(tune.values[i]-Tune.MIN[i]);
            labels[i].setText(new String[]{"水平视野","矫正强度","左右取景","俯仰角","水平校正"}[i]+"   "+tune.values[i]+(i==1?"%":"°"));
            edit.putInt("v"+i,tune.values[i]);
        }
        edit.apply();
        info.setText("MP4    "+tune.width()+" × "+tune.height()+"     ·     实际视野 "+(float)tune.safeFov()+"°");
        refresh(45);
    }
    private void controls(){
        pick.setEnabled(!busy);file.setEnabled(!busy);
        boolean can=clip!=null&&!busy&&ready;
        for(View v:new View[]{play,compare,timeline,full,save,all}){
            boolean active=can || v==save&&busy || v==all&&!busy&&items.size()>1;
            v.setEnabled(active);v.setAlpha(active?1f:.45f);
        }
        all.setText(items.size()>1?"全部 ("+items.size()+")":"导出全部");
        save.setText(busy?"取消导出":"保存到相册");
        bar.setVisibility(busy?View.VISIBLE:View.GONE);
        open.setVisibility(!busy&&result!=null?View.VISIBLE:View.GONE);
        if(busy||playing)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private void pick(){
        if(busy)return;
        pause();
        Intent it=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        startActivityForResult(it,42);
    }
    @Override protected void onActivityResult(int code,int ok,Intent it){
        super.onActivityResult(code,ok,it);
        if(code!=42||ok!=RESULT_OK||it==null)return;
        ArrayList<Uri> files=new ArrayList<>();
        if(it.getClipData()!=null)for(int i=0;i<it.getClipData().getItemCount();i++)files.add(it.getClipData().getItemAt(i).getUri());
        else if(it.getData()!=null)files.add(it.getData());
        if(!files.isEmpty()) importClips(files);
    }
    void importClips(ArrayList<Uri> list){
        items.clear();titles.clear();items.addAll(list);
        for(Uri uri:items)titles.add(Clip.title(this,uri));
        select(0);
    }
    private void chooseClip(){
        if(busy)return;
        if(items.size()<2){pick();return;}
        new AlertDialog.Builder(this).setTitle("选择片段").setItems(titles.toArray(new String[0]),(d,i)->select(i)).show();
    }
    private void select(int i){
        pause(); index=i;position=0;ready=false;scale=1;dx=dy=0;
        file.setText("▼  "+(i+1)+" / "+items.size()+"    "+titles.get(i));
        empty.setText("正在读取录像…");empty.setVisibility(View.VISIBLE);tag.setVisibility(View.GONE);
        controls();note("正在建立帧索引");Uri uri=items.get(i);
        int version=++loadId;
        worker.execute(()->{
            if(clip!=null){clip.close();clip=null;}
            resetScreen();
            try {
                Clip loaded=Clip.load(this,uri,()->dead||version!=loadId);clip=loaded;
                post(()->{
                    if(version!=loadId)return;
                    ready=true;clock();controls();
                    note(loaded.w+" × "+loaded.h+"  ·  "+(float)loaded.fps+" fps   ·   "+(loaded.hasAudio?"预览静音":"无音轨"));
                    refresh(0);
                });
            }catch(Exception e){post(()->{if(version==loadId){empty.setText("无法打开，点击重新选择");note(reason(e));controls();}});}
        });
    }
    private volatile int loadId;
    private String stamp(long us){return String.format(java.util.Locale.ROOT,"%02d:%02d",us/60000000,(us/1000000)%60);}
    private void clock(){
        Clip c=clip;if(c==null)return;
        time.setText(stamp(position)+" / "+stamp(c.duration));
        timeline.setProgress((int)(position*10000/Math.max(1,c.end())));
    }
    private void pause(){playing=false;play.setText("▶");revision.incrementAndGet();controls();}
    private void toggle(){
        if(playing)pause();
        else if(ready&&clip!=null){if(position>=clip.end())position=0;playing=true;play.setText("Ⅱ");controls();refresh(0);}
    }
    private void resetScreen(){
        if(screen!=null)screen.close();screen=null;shown=-1;
    }
    private void refresh(int delay){
        if(!ready||busy||dead||!texture.isAvailable()||clip==null)return;
        int id=revision.incrementAndGet();
        handler.postDelayed(()->{
            if(id!=revision.get()||dead||!texture.isAvailable())return;
            Tune t=tune.copy(); long target=position; boolean run=playing,cmp=comparing;
            float z=scale,x=dx,y=dy;
            worker.execute(()->{
                if(id!=revision.get()||output==null||clip==null)return;
                try {
                    if(screen==null)screen=new Projection(output);
                    if(!run&&shown==target&&screen.hasFrame){screen.show(t,cmp,z,x,y,-1);
                        post(()->{if(id==revision.get()){empty.setVisibility(View.GONE);tag.setVisibility(View.VISIBLE);}});
                        return;}
                    long[] base={-1,-1};boolean[] first={true};
                    shown=-1;
                    Video.decode(clip,screen,target,()->id!=revision.get(),pts->{
                        if(first[0]){base[0]=System.nanoTime();base[1]=pts;first[0]=false;}
                        if(run){
                            long wait=(pts-base[1])*1000-(System.nanoTime()-base[0]);
                            if(wait>0)Thread.sleep(Math.min(wait/1000000,200));
                        }
                        if(id!=revision.get())return false;
                        screen.show(t,cmp,z,x,y,-1);shown=pts;
                        post(()->{if(id==revision.get()){
                            position=pts;clock();empty.setVisibility(View.GONE);tag.setVisibility(View.VISIBLE);
                        }});
                        return run;
                    });
                    if(first[0])throw new java.io.IOException("该位置没有可解码帧");
                    if(run)post(()->{if(id==revision.get())pause();});
                }catch(Exception e){
                    resetScreen();
                    post(()->{if(id==revision.get()){pause();note(reason(e));}});
                }
            });
        },delay);
    }
    private void export(boolean batch){
        if(busy||items.isEmpty())return;
        pause();busy=true;cancel=false;result=null;bar.setProgress(0);controls();layout();
        note("正在导出，请保持应用在前台");
        ArrayList<Uri> queue=new ArrayList<>();if(batch)queue.addAll(items);else queue.add(items.get(index));
        Uri current=items.get(index);Tune t=tune.copy();
        worker.execute(()->{
            resetScreen();int done=0;String error="";Uri last=null;
            for(int i=0;i<queue.size()&&!cancel;i++){
                final int n=i;Clip extra=null;
                try{
                    Clip source=clip;
                    if(!queue.get(i).equals(current)||source==null) source=extra=Clip.load(this,queue.get(i),()->cancel);
                    last=Video.save(this,source,t,()->cancel,p->post(()->{
                        bar.setProgress((100*n+p)/queue.size());
                        note("导出 "+(n+1)+" / "+queue.size()+"   ·   "+p+"%   请保持应用在前台");
                    }));done++;
                }catch(Exception e){if(!cancel)error=reason(e);}
                finally{if(extra!=null)extra.close();}
            }
            final Uri saved=last;
            String message=(cancel?"已取消，保留 ":"已保存 ")+done+" / "+queue.size()+" 段到 Movies/LensFix"+(error.isEmpty()?"":"。"+error);
            post(()->{busy=false;result=saved;layout();controls();note(message);refresh(0);});
        });
    }
    private void viewResult(){
        try {startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(result,"video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
        catch(ActivityNotFoundException e){note("请到相册的 LensFix 中查看");}
    }
    @Override public void onSurfaceTextureAvailable(SurfaceTexture s,int w,int h){
        worker.execute(()->output=new Surface(s)); refresh(0);
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s,int w,int h){refresh(50);}
    @Override public void onSurfaceTextureUpdated(SurfaceTexture s){}
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s){
        revision.incrementAndGet();
        if(dead)return true;
        worker.execute(()->{resetScreen();if(output!=null)output.release();output=null;s.release();});
        return false;
    }
    @Override protected void onPause(){super.onPause();if(playing)pause();}
    @Override public void onBackPressed(){
        if(busy){note("导出中，如需退出请先取消导出");return;}
        if(customFull){customFull=false;layout();return;}
        super.onBackPressed();
    }
    @Override protected void onDestroy(){
        dead=true;cancel=true;revision.incrementAndGet();handler.removeCallbacksAndMessages(null);
        worker.execute(()->{resetScreen();if(output!=null)output.release();if(clip!=null)clip.close();});
        worker.shutdown();super.onDestroy();
    }
}
