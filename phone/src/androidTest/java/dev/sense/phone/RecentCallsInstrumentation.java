package dev.sense.phone;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.CallLog.Calls;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** Emulator fixtures and intercepted ACTION_DIAL only; refuses default-Phone call routing. */
final class RecentCallsInstrumentation {
    private final Instrumentation test;private PhoneActivity activity;private final List<Uri> fixtures=new ArrayList<>();
    RecentCallsInstrumentation(Instrumentation test){this.test=test;}
    private void ui(Runnable action){Throwable[] error={null};test.runOnMainSync(()->{try{action.run();}catch(Throwable e){error[0]=e;}});if(error[0]!=null)throw new AssertionError(error[0]);}
    private void check(boolean value,String why){if(!value)throw new AssertionError(why);}
    private View find(View root,String label){if(!root.isShown())return null;if(label.equals(root.getContentDescription())||root instanceof TextView t&&label.contentEquals(t.getText()))return root;if(root instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){View hit=find(group.getChildAt(i),label);if(hit!=null)return hit;}return null;}
    private View find(String label){return find(activity.getWindow().getDecorView(),label);}
    private void await(BooleanSupplier condition,String why)throws Exception{for(int i=0;i<120;i++){boolean[] done={false};ui(()->done[0]=condition.getAsBoolean());if(done[0])return;Thread.sleep(60);}throw new AssertionError(why);}
    private void seed(String number,String name,int type,int presentation,long date){ContentValues values=new ContentValues();values.put(Calls.NUMBER,number);values.put(Calls.CACHED_NAME,name);values.put(Calls.TYPE,type);values.put(Calls.NUMBER_PRESENTATION,presentation);values.put(Calls.DATE,date);values.put(Calls.DURATION,0);fixtures.add(test.getTargetContext().getContentResolver().insert(Calls.CONTENT_URI,values));}
    void run(){
        Bundle result=new Bundle();Instrumentation.ActivityMonitor monitor=null;CountDownLatch release=new CountDownLatch(1);
        try{
            Context context=test.getTargetContext();
            check(!context.getSystemService(android.app.role.RoleManager.class).isRoleHeld(android.app.role.RoleManager.ROLE_DIALER),"Refusing test while Sense is default Phone");
            test.getUiAutomation().grantRuntimePermission(context.getPackageName(),android.Manifest.permission.READ_CALL_LOG);
            test.getUiAutomation().adoptShellPermissionIdentity(android.Manifest.permission.READ_CALL_LOG,android.Manifest.permission.WRITE_CALL_LOG);
            context.getContentResolver().delete(Calls.CONTENT_URI,"("+Calls.NUMBER+"=? AND "+Calls.CACHED_NAME+"=?) OR ("+Calls.NUMBER+"=? AND "+Calls.CACHED_NAME+"=?) OR ("+Calls.NUMBER+"=? AND "+Calls.CACHED_NAME+"=?) OR ("+Calls.NUMBER+"=? AND "+Calls.CACHED_NAME+"=?)",new String[]{"5550182070","Older outgoing fixture","5550182071","Latest incoming fixture","5550182072","Hidden fixture","5550182073","New latest fixture"});
            long now=System.currentTimeMillis()+60000;
            seed("5550182070","Older outgoing fixture",Calls.OUTGOING_TYPE,Calls.PRESENTATION_ALLOWED,now);
            seed("5550182071","Latest incoming fixture",Calls.INCOMING_TYPE,Calls.PRESENTATION_ALLOWED,now+1000);
            activity=(PhoneActivity)test.startActivitySync(new Intent(context,PhoneActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            await(()->activity.hasWindowFocus()&&find("Latest incoming fixture")!=null,"Phone tab did not show recent calls");
            test.waitForIdleSync();try(var image=context.openFileOutput("phone-tab-recents.png",0)){var screenshot=test.getUiAutomation().takeScreenshot();screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,image);screenshot.recycle();}
            check("5550182071".equals(RecentCalls.latestNumber(context)),"Recall incorrectly filtered to outgoing calls");
            IntentFilter filter=new IntentFilter(Intent.ACTION_DIAL);filter.addDataScheme("tel");monitor=new Instrumentation.ActivityMonitor(filter,new Instrumentation.ActivityResult(Activity.RESULT_CANCELED,null),true);test.addMonitor(monitor);
            Instrumentation.ActivityMonitor intercepted=monitor;
            ui(()->find("Call").performClick());await(()->intercepted.getHits()==1,"Empty Call did not reuse latest number");
            var digits=PhoneActivity.class.getDeclaredField("digits");digits.setAccessible(true);check("5550182071".equals(digits.get(activity)),"Wrong recalled digits");
            seed("5550182072","Hidden fixture",Calls.INCOMING_TYPE,Calls.PRESENTATION_RESTRICTED,now+2000);
            check(RecentCalls.latestNumber(context).isEmpty(),"Private caller was recalled");
            ui(()->find("Delete digit").performLongClick());ui(()->find("Call").performClick());
            await(()->find("Call").isEnabled(),"Private lookup did not finish");check(monitor.getHits()==1,"Private latest call fell back to another number");
            seed("5550182073","New latest fixture",Calls.MISSED_TYPE,Calls.PRESENTATION_ALLOWED,now+3000);
            var workerField=PhoneActivity.class.getDeclaredField("callWorker");workerField.setAccessible(true);ExecutorService worker=(ExecutorService)workerField.get(activity);
            worker.execute(()->{try{release.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}});
            ui(()->find("Call").performClick());
            ui(()->{View digit=find("1");((View)digit.getParent()).performClick();});release.countDown();
            await(()->find("Call").isEnabled(),"Recall did not settle after typing");
            check("1".equals(digits.get(activity))&&monitor.getHits()==1,"Async recall replaced typed digits or placed a call");
            result.putString("result","PASS: Phone-tab recents, latest incoming recall through intercepted dialer route, private-number refusal and typing-during-recall cancellation; no call placed");
        }catch(Throwable e){result.putString("error",android.util.Log.getStackTraceString(e));}
        finally{
            release.countDown();if(monitor!=null)test.removeMonitor(monitor);if(activity!=null)ui(activity::finish);
            try{for(Uri row:fixtures)if(row!=null)test.getTargetContext().getContentResolver().delete(Calls.CONTENT_URI,Calls._ID+"=?",new String[]{row.getLastPathSegment()});}catch(Throwable e){result.putString("cleanupError",e.toString());}finally{test.getUiAutomation().dropShellPermissionIdentity();}
        }
        test.finish(result.containsKey("error")?Activity.RESULT_CANCELED:Activity.RESULT_OK,result);
    }
}
