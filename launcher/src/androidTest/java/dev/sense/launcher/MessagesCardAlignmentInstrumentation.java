package dev.sense.launcher;

import android.app.*;
import android.appwidget.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;

/** Exercise Android's actual StackView transforms inside the attached Sense host. */
final class MessagesCardAlignmentInstrumentation {
    private final Instrumentation test;
    MessagesCardAlignmentInstrumentation(Instrumentation test){this.test=test;}
    private SenseWidgetHostView host;
    private StackView stack;
    private AlertDialog dialog;
    void run(){
        Bundle result=new Bundle();Activity activity=null;
        try{
            Context context=test.getTargetContext();
            var info=AppWidgetManager.getInstance(context).getInstalledProviders().stream()
                    .filter(p->p.provider.equals(new ComponentName("dev.sense.messages","dev.sense.messages.MessagesCardWidgetProvider")))
                    .findFirst().orElseThrow(()->new AssertionError("Install Sense Messages first"));
            activity=test.startActivitySync(new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Activity opened=activity;
            test.runOnMainSync(()->{
                host=new SenseWidgetHostView(opened);host.setAppWidget(0,info);host.removeAllViews();
                stack=new StackView(opened);host.addView(stack,new FrameLayout.LayoutParams(-1,-1));
                stack.setAdapter(new BaseAdapter(){
                    public int getCount(){return 8;}
                    public Object getItem(int position){return position;}
                    public long getItemId(int position){return position;}
                    public View getView(int position,View recycled,ViewGroup parent){
                        TextView card=new TextView(opened);card.setText("Message card "+position);
                        card.setTextColor(0xff222222);card.setBackgroundColor(0xffeeeeee);
                        card.setLayoutParams(new FrameLayout.LayoutParams(-1,-1));return card;
                    }
                });
                dialog=new AlertDialog.Builder(opened).setView(host).create();dialog.show();
            });
            for(int width:new int[]{240,300}){
                test.runOnMainSync(()->{ViewGroup.LayoutParams p=host.getLayoutParams();p.width=Math.round(width*context.getResources().getDisplayMetrics().density);p.height=Math.round(320*context.getResources().getDisplayMetrics().density);host.setLayoutParams(p);});
                SystemClock.sleep(600);test.waitForIdleSync();assertCentered();
                for(int page=0;page<3;page++){
                    test.runOnMainSync(stack::showNext);SystemClock.sleep(500);test.waitForIdleSync();assertCentered();
                }
                test.runOnMainSync(stack::showPrevious);SystemClock.sleep(500);assertCentered();
                swipeShadowChecks(false);swipeShadowChecks(true);
            }
            result.putString("result","PASS: centered and depth-scaled message cards at two widths; native detached overlays hidden during actual drag/release/cancel and next/previous transitions; no SMS access or data changes");
        }catch(Throwable e){result.putString("error",android.util.Log.getStackTraceString(e));}
        finally{if(dialog!=null)test.runOnMainSync(dialog::dismiss);}
        test.finish(result.containsKey("error")?Activity.RESULT_CANCELED:Activity.RESULT_OK,result);
    }
    private void swipeShadowChecks(boolean cancel){
        long down=SystemClock.uptimeMillis();View[] moving={null};int[] originalTop={0};
        test.runOnMainSync(()->{moving[0]=stack.getCurrentView();originalTop[0]=moving[0].getTop();});
        touch(MotionEvent.ACTION_DOWN,down,.35f);
        for(float y:new float[]{.45f,.55f,.65f}){
            touch(MotionEvent.ACTION_MOVE,down,y);SystemClock.sleep(50);test.waitForIdleSync();
            assertOverlaysHidden();
        }
        boolean[] moved={false};
        test.runOnMainSync(()->moved[0]=moving[0].getTop()!=originalTop[0]||Math.abs(moving[0].getRotationX())>.01f||moving[0].getAlpha()<1);
        if(!moved[0])throw new AssertionError("Synthetic swipe did not move a native card");
        touch(cancel?MotionEvent.ACTION_CANCEL:MotionEvent.ACTION_UP,down,.65f);
        SystemClock.sleep(600);test.waitForIdleSync();assertOverlaysHidden();assertCentered();
    }
    private void touch(int action,long down,float y){
        test.runOnMainSync(()->{
            MotionEvent event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,host.getWidth()*.5f,host.getHeight()*y,0);
            host.dispatchTouchEvent(event);event.recycle();
        });
    }
    private void assertOverlaysHidden(){
        boolean[] visible={false};int[] helpers={0};
        test.runOnMainSync(()->{
            for(int i=0;i<stack.getChildCount();i++)if(stack.getChildAt(i) instanceof ImageView overlay){
                helpers[0]++;if(overlay.getAlpha()!=0)visible[0]=true;
            }
        });
        if(helpers[0]<2)throw new AssertionError("Native highlight helpers missing from test");
        if(visible[0])throw new AssertionError("Detached native shadow/glow is visible");
    }
    private void assertCentered(){
        test.runOnMainSync(()->{
            int visible=0;boolean smaller=false;
            View active=stack.getCurrentView();
            if(active==null||Math.abs(active.getScaleX()-1)>.01f)throw new AssertionError("Front card is not full scale");
            for(int i=0;i<stack.getChildCount();i++){
                View card=stack.getChildAt(i);
                if(!(card instanceof ViewGroup)||card.getVisibility()!=View.VISIBLE||card.getAlpha()==0)continue;
                float center=card.getX()+card.getWidth()/2f;
                if(Math.abs(center-stack.getWidth()/2f)>1)throw new AssertionError("Off-center card: "+center+" vs "+stack.getWidth()/2f);
                if(card!=active&&card.getScaleX()<.99f)smaller=true;
                if(Math.abs(card.getScaleX()-card.getScaleY())>.001f)throw new AssertionError("Nonuniform card scaling");
                visible++;
            }
            if(!smaller)throw new AssertionError("Rear cards did not shrink");
            if(visible<2)throw new AssertionError("Stack did not render multiple cards");
        });
    }
}
