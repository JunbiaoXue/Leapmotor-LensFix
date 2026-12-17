package io.lensfix.app;

final class Tune {
    static final String[] NAMES={"前视","后视","左视","右视","四路"};
    static final int[] MIN={65,80,-22,-10,-8},MAX={122,116,22,18,8};
    static final float[] PITCH={13.5f,22,30,30};
    int view;
    int[] values={96,100,0,1,0};
    Tune copy() { Tune t=new Tune(); t.view=view; t.values=values.clone(); return t; }
    int width(){return view==4?1920:960;}
    int height(){return width()*9/16;}
    double safeFov() {
        double f=values[0];
        while(f>30&&!inside(Math.tan(Math.toRadians(f/2)))) f-=0.5;
        return f;
    }
    // Same boundary test as the desktop projection. All coordinates refer to one 960x768 quadrant.
    private boolean inside(double half) {
        for(int n=0;n<4;n++){
            if(view!=4&&view!=n)continue;
            double p=Math.toRadians(values[3]-PITCH[n]),a=Math.toRadians(values[2]),r=Math.toRadians(values[4]);
            double cp=Math.cos(p),sp=Math.sin(p),ca=Math.cos(a),sa=Math.sin(a),cr=Math.cos(r),sr=Math.sin(r);
            for(int j=0;j<4;j++) for(int i=0;i<=32;i++){
                double t=i/16.-1,side=j%2==0?-1:1;
                double x=(j<2?t:side)*half,y=(j<2?side:t)*half*9/16;
                double X=x*ca+sa,Z=ca-x*sa,Y=y*cp+Z*sp;
                Z=Z*cp-y*sp;
                double rho=Math.sqrt(X*X+Y*Y),angle=Math.atan2(rho,Z);
                double k=276*(1+(1-values[1]*.01)*angle*angle*.35)*angle/Math.max(rho,1e-9);
                double v=384+(X*sr+Y*cr)*k;
                if(v<(n<2?102:43)||v>670||rho*k>(n==1?354:385)) return false;
            }
        }
        return true;
    }
}
