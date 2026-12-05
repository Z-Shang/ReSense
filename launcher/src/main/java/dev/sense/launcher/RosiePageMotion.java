package dev.sense.launcher;

import android.graphics.Matrix;

/** Two visible slots of Rosie's radius-900, 45-degree ring, normalized by its 530px page. */
final class RosiePageMotion {
    private final float[] values=new float[9];
    float x,depth,yaw;

    void matrix(Matrix matrix,float width,float height,int direction,float progress,boolean incoming){
        float p=Math.max(0,Math.min(1,progress));
        float angle=direction*45f*(incoming?1-p:-p);
        // Main_00's local yaw at frames 410..440: 0 -> -30 at
        // frame 420 -> 0. The incoming slot retains its authored +45 yaw.
        float twist=incoming?0:(p<=1f/3?90*p:45*(1-p));
        yaw=angle-direction*twist;
        double radians=Math.toRadians(angle),rotation=Math.toRadians(yaw);
        float radius=width*900f/530f;
        x=radius*(float)Math.sin(radians);
        depth=radius*(1-(float)Math.cos(radians));
        // Modern pinhole camera: width-relative focal distance keeps perspective
        // consistent across density/aspect ratios. HTC's runtime camera is unknown.
        float focal=width*2.4f,denominator=focal+depth;
        values[0]=focal*(float)Math.cos(rotation)/denominator;values[1]=0;values[2]=focal*x/denominator;
        values[3]=0;values[4]=focal/denominator;values[5]=0;
        values[6]=(float)Math.sin(rotation)/denominator;values[7]=0;values[8]=1;
        matrix.setValues(values);
        matrix.preTranslate(-width/2,-height/2);
        matrix.postTranslate(width/2,height/2);
    }
}
