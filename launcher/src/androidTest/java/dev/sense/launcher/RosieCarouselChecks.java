package dev.sense.launcher;

import android.graphics.Matrix;

final class RosieCarouselChecks {
    static void run(){
        RosiePageMotion motion=new RosiePageMotion();Matrix matrix=new Matrix();
        for(float width:new float[]{360,1080})for(float height:new float[]{640,2400})for(int direction:new int[]{-1,1}){
            for(boolean incoming:new boolean[]{false,true}){
                motion.matrix(matrix,width,height,direction,incoming?1:0,incoming);
                if(!matrix.isIdentity())throw new AssertionError("Page endpoint is not identity");
                for(int step=0;step<=100;step++){
                    float p=step/100f;
                    motion.matrix(matrix,width,height,direction,p,incoming);
                    float[] corners={0,0,width,0,width,height,0,height};matrix.mapPoints(corners);
                    for(float point:corners)if(!Float.isFinite(point)||Math.abs(point)>8*Math.max(width,height))throw new AssertionError("Invalid ring projection");
                    if(motion.depth<0)throw new AssertionError("Page approached camera instead of receding");
                }
            }
            motion.matrix(matrix,width,height,direction,.5f,false);
            if(Math.abs(motion.yaw+direction*45)>.001f)throw new AssertionError("Recovered outgoing twist missing");
            if(motion.depth<=0)throw new AssertionError("Midpoint has no depth");
            float[] center={width/2,height/2, width/2,height/2+100};matrix.mapPoints(center);
            if(Math.abs(center[3]-center[1])>=100)throw new AssertionError("Distant page did not shrink");
            float outgoingX=center[0];
            motion.matrix(matrix,width,height,-direction,.5f,false);float[] mirror={width/2,height/2};matrix.mapPoints(mirror);
            if(Math.abs(outgoingX+mirror[0]-width)>.01f)throw new AssertionError("Reverse orbit is not mirrored");
            motion.matrix(matrix,width,height,direction,.5f,true);
            if(Math.abs(motion.yaw-direction*22.5f)>.001f)throw new AssertionError("Incoming authored orientation missing");
        }
    }
}
