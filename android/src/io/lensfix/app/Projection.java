package io.lensfix.app;

import android.graphics.SurfaceTexture;
import android.opengl.*;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import java.nio.*;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import static android.opengl.EGL14.*;
import static android.opengl.GLES20.*;

// One EGL thread owns both the external decoder texture and the target surface.
// Preview and export use the same fragment program. Only preview applies touch zoom.
final class Projection implements AutoCloseable {
    private static final String VERT =
        "attribute vec2 pos; varying vec2 uv; void main(){gl_Position=vec4(pos,0.,1.);uv=vec2(.5+.5*pos.x,.5-.5*pos.y);}";
    private static final String FRAG =
        "#extension GL_OES_EGL_image_external : require\n"+
        "precision highp float; varying vec2 uv; uniform samplerExternalOES image; uniform mat4 st;"+
        "uniform vec4 cam; uniform vec4 orient; uniform vec3 zoom;"+
        "void main(){vec2 q=(uv-.5)/zoom.x+.5+zoom.yz; float n=cam.x; vec2 at;"+
        "if(cam.y<0.){at=(n>3.5)?uv:(uv+vec2(mod(n,2.),floor(n/2.)))*.5;} else {"+
        "if(n>3.5){vec2 tile=floor(2.*q); n=tile.x+2.*tile.y; q=fract(2.*q);}"+
        "float pitch=cam.w-radians(n<.5?13.5:(n<1.5?22.:30.));"+
        "vec2 xy=(q*2.-1.)*vec2(1.,.5625)*cam.y;"+
        "float x=xy.x*orient.x+orient.y; float z=orient.x-xy.x*orient.y;"+
        "float y=xy.y*cos(pitch)+z*sin(pitch); z=z*cos(pitch)-xy.y*sin(pitch);"+
        "float rho=length(vec2(x,y)); float a=atan(rho,z);"+
        "float k=276.*(1.+(1.-cam.z)*a*a*.35)*a/max(rho,0.000001);"+
        "vec2 c=vec2(n<.5?478.:480.,384.)+vec2(x*orient.z-y*orient.w,x*orient.w+y*orient.z)*k;"+
        "at=(c/vec2(960.,768.)+vec2(mod(n,2.),floor(n/2.)))*.5;}"+
        "gl_FragColor=texture2D(image,(st*vec4(at.x,1.-at.y,0.,1.)).xy);}";
    private final FloatBuffer vertices=ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final Semaphore ready=new Semaphore(0);
    private final float[] matrix=new float[16];
    private EGLDisplay display=EGL_NO_DISPLAY;
    private EGLContext context=EGL_NO_CONTEXT;
    private EGLSurface surface=EGL_NO_SURFACE;
    private SurfaceTexture texture;
    private int program,cam,orient,zoom,st;
    private Tune cached;
    private float half;
    Surface input;
    boolean hasFrame;

    Projection(Surface output) {
        try {
            display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
            int[] pair=new int[2];
            check(eglInitialize(display,pair,0,pair,1));
            EGLConfig[] config=new EGLConfig[1];
            int[] attrs={EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,
                         EGL_SURFACE_TYPE,EGL_WINDOW_BIT,0x3142,1,EGL_NONE};
            check(eglChooseConfig(display,attrs,0,config,0,1,pair,0)&&pair[0]>0);
            context=eglCreateContext(display,config[0],EGL_NO_CONTEXT,new int[]{EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE},0);
            surface=eglCreateWindowSurface(display,config[0],output,new int[]{EGL_NONE},0);
            check(eglMakeCurrent(display,surface,surface,context));
            program=glCreateProgram();
            attach(GL_VERTEX_SHADER,VERT); attach(GL_FRAGMENT_SHADER,FRAG);
            glLinkProgram(program); glGetProgramiv(program,GL_LINK_STATUS,pair,0);
            if(pair[0]!=1) throw new IllegalStateException(glGetProgramInfoLog(program));
            glUseProgram(program);
            vertices.put(new float[]{-1,-1,1,-1,-1,1,1,1}).position(0);
            int position=glGetAttribLocation(program,"pos");
            glEnableVertexAttribArray(position); glVertexAttribPointer(position,2,GL_FLOAT,false,0,vertices);
            cam=glGetUniformLocation(program,"cam"); orient=glGetUniformLocation(program,"orient");
            st=glGetUniformLocation(program,"st"); zoom=glGetUniformLocation(program,"zoom");
            glGenTextures(1,pair,0);
            int target=GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
            glBindTexture(target,pair[0]);
            glTexParameteri(target,GL_TEXTURE_MIN_FILTER,GL_LINEAR); glTexParameteri(target,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(target,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE); glTexParameteri(target,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
            texture=new SurfaceTexture(pair[0]);
            texture.setOnFrameAvailableListener(x->ready.release(),new Handler(Looper.getMainLooper()));
            input=new Surface(texture);
        } catch(RuntimeException e) {close(); throw e;}
    }
    private void check(boolean ok) {
        if(!ok) throw new IllegalStateException("无法创建渲染画面，EGL "+Integer.toHexString(eglGetError()));
    }
    private void attach(int type,String code) {
        int shader=glCreateShader(type);
        glShaderSource(shader,code); glCompileShader(shader);
        int[] ok=new int[1]; glGetShaderiv(shader,GL_COMPILE_STATUS,ok,0);
        if(ok[0]!=1) throw new IllegalStateException(glGetShaderInfoLog(shader));
        glAttachShader(program,shader); glDeleteShader(shader);
    }
    void receive() throws Exception {
        if(!ready.tryAcquire(5,TimeUnit.SECONDS)) throw new IllegalStateException("解码器未返回画面");
        texture.updateTexImage(); texture.getTransformMatrix(matrix); hasFrame=true;
    }
    private void draw(Tune t,int x,int y,int w,int h,boolean original,float scale,float dx,float dy) {
        glViewport(x,y,w,h);
        if(cached!=t) { cached=t; half=(float)Math.tan(Math.toRadians(t.safeFov()/2)); }
        glUniform4f(cam,t.view,original?-1:half,t.values[1]/100f,(float)Math.toRadians(t.values[3]));
        double a=Math.toRadians(t.values[2]),r=Math.toRadians(t.values[4]);
        glUniform4f(orient,(float)Math.cos(a),(float)Math.sin(a),(float)Math.cos(r),(float)Math.sin(r));
        glUniform3f(zoom,scale,dx,dy);
        glUniformMatrix4fv(st,1,false,matrix,0);
        glDrawArrays(GL_TRIANGLE_STRIP,0,4);
    }
    void show(Tune t,boolean compare,float z,float dx,float dy,long pts) {
        int[] size=new int[2];
        check(eglMakeCurrent(display,surface,surface,context));
        eglQuerySurface(display,surface,EGL_WIDTH,size,0); eglQuerySurface(display,surface,EGL_HEIGHT,size,1);
        int w=size[0],h=size[1],cw=compare?w/2:w;
        glClearColor(.018f,.028f,.04f,1); glClear(GL_COLOR_BUFFER_BIT);
        if(compare) {
            int ow=Math.min(cw,h*5/4),oh=ow*4/5;
            draw(t,(cw-ow)/2,(h-oh)/2,ow,oh,true,1,0,0);
        }
        int dw=Math.min(cw,h*16/9),dh=Math.min(h,dw*9/16);
        draw(t,w-cw+(cw-dw)/2,(h-dh)/2,dw,dh,false,z,dx,dy);
        if(pts>=0) check(EGLExt.eglPresentationTimeANDROID(display,surface,pts*1000));
        check(eglSwapBuffers(display,surface));
    }
    public void close() {
        if(input!=null)input.release();
        if(texture!=null)texture.release();
        if(display!=EGL_NO_DISPLAY) {
            eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
            if(surface!=EGL_NO_SURFACE) eglDestroySurface(display,surface);
            if(context!=EGL_NO_CONTEXT) eglDestroyContext(display,context);
            eglReleaseThread(); eglTerminate(display);
        }
    }
}
