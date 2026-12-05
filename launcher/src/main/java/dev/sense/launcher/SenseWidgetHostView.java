package dev.sense.launcher;

import android.appwidget.AppWidgetHostView;
import android.content.Context;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.StackView;
import android.widget.ImageView;

/** Observes the gesture before its RemoteViews descendants, even if they disallow interception. */
final class SenseWidgetHostView extends AppWidgetHostView {
    private final int touchSlop;
    private float downX,downY;
    private long downTime;
    private boolean pending,claimed;
    private final ViewTreeObserver.OnPreDrawListener centerMessageCards=()->{
        var info=getAppWidgetInfo();
        if(info!=null && info.provider!=null
                && info.provider.getPackageName().equals("dev.sense.messages")
                && info.provider.getClassName().equals("dev.sense.messages.MessagesCardWidgetProvider"))centerCardStacks(this);
        return true;
    };
    private static void centerCardStacks(View view){
        if(view instanceof StackView stack){
            // Stock Messages_Card_ListItem.m10 keeps X=269 throughout its track.
            // Android StackView instead translates each slot sideways. Correct only
            // that perspective translation; retain touch offsets, Y, and animations.
            View active=stack.getCurrentView();
            float frontY=active==null?0:active.getTranslationY();
            for(int i=0;i<stack.getChildCount();i++){
                View card=stack.getChildAt(i);
                if(card instanceof ImageView){
                    // StackView's separate glow/click bitmaps use its original
                    // transforms and detach from our centered/scaled frames.
                    // The HTC card bitmap already includes the attached shadow.
                    // Keep these helpers measured, but never paint the extra glow.
                    if(card.getAlpha()!=0)card.setAlpha(0);
                    continue;
                }
                if(!(card instanceof ViewGroup))continue;
                float x=(stack.getWidth()-card.getWidth())/2f-stack.getPaddingLeft();
                if(card.getWidth()>0 && Math.abs(card.getTranslationX()-x)>.01f)card.setTranslationX(x);
                // Adapt the ROM's 1.00/.90/.79/.65 progression to Android's
                // three rear slots. Interpolate as native slots animate; keep
                // their top edges anchored so smaller cards remain visible above.
                float depth=frontY<=0?0:Math.max(0,Math.min(3,3*(frontY-card.getTranslationY())/frontY));
                float scale=cardScale(depth);
                card.setPivotX(card.getWidth()/2f);card.setPivotY(0);
                if(Math.abs(card.getScaleX()-scale)>.001f)card.setScaleX(scale);
                if(Math.abs(card.getScaleY()-scale)>.001f)card.setScaleY(scale);
            }
        }else if(view instanceof ViewGroup group){
            for(int i=0;i<group.getChildCount();i++)centerCardStacks(group.getChildAt(i));
        }
    }
    private static float cardScale(float depth){
        if(depth<=1)return 1-.10f*depth;
        if(depth<=2)return .90f-.11f*(depth-1);
        return .79f-.14f*(depth-2);
    }
    private final Runnable hold=()->{
        if(!pending || !isAttachedToWindow() || !isShown())return;
        pending=false;
        if(performLongClick()) {
            claimed=true;
            // Clear pressed state and pending clicks/long presses inside the widget.
            MotionEvent cancel=MotionEvent.obtain(downTime,SystemClock.uptimeMillis(),MotionEvent.ACTION_CANCEL,downX,downY,0);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
        }
    };
    SenseWidgetHostView(Context context){super(context);touchSlop=ViewConfiguration.get(context).getScaledTouchSlop();}
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        switch(event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                clearHold();claimed=false;
                downX=event.getX();downY=event.getY();downTime=event.getDownTime();
                pending=true;
                // Queue before forwarding DOWN, so the launcher timer precedes child timers.
                postDelayed(hold,ViewConfiguration.getLongPressTimeout());
                break;
            case MotionEvent.ACTION_MOVE:
                if(Math.abs(event.getX()-downX)>touchSlop || Math.abs(event.getY()-downY)>touchSlop)clearHold();
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                clearHold();break;
        }
        return claimed || super.dispatchTouchEvent(event);
    }
    @Override protected void onSizeChanged(int width,int height,int oldWidth,int oldHeight) {
        super.onSizeChanged(width,height,oldWidth,oldHeight);
        if(width>0 && height>0 && getAppWidgetInfo()!=null) {
            float density=getResources().getDisplayMetrics().density;
            updateAppWidgetSize(new android.os.Bundle(),java.util.List.of(new android.util.SizeF(width/density,height/density)));
        }
    }
    private void clearHold(){pending=false;removeCallbacks(hold);}
    @Override public void cancelLongPress(){super.cancelLongPress();clearHold();}
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();getViewTreeObserver().addOnPreDrawListener(centerMessageCards);}
    @Override protected void onDetachedFromWindow(){getViewTreeObserver().removeOnPreDrawListener(centerMessageCards);clearHold();super.onDetachedFromWindow();}
}
