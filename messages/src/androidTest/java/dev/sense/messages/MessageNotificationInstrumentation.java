package dev.sense.messages;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.Telephony;
import java.util.*;

/** Real notifications/mark-read receiver and intercepted SMS transport; no carrier send. */
final class MessageNotificationInstrumentation {
    private final Instrumentation test;private final List<Uri> fixtures=new ArrayList<>();
    MessageNotificationInstrumentation(Instrumentation test){this.test=test;}
    private void check(boolean value,String why){if(!value)throw new AssertionError(why);}
    private Notification notification(Context c,long thread){for(var n:c.getSystemService(NotificationManager.class).getActiveNotifications())if(n.getTag().equals("thread:"+thread))return n.getNotification();return null;}
    private Notification awaitNotice(Context c,long thread){long end=SystemClock.uptimeMillis()+6000;Notification n;while((n=notification(c,thread))==null&&SystemClock.uptimeMillis()<end)SystemClock.sleep(40);return n;}
    private void awaitGone(Context c,long thread){long end=SystemClock.uptimeMillis()+6000;while(notification(c,thread)!=null&&SystemClock.uptimeMillis()<end)SystemClock.sleep(40);}
    private Notification.Action action(Notification n,int semantic){if(n!=null&&n.actions!=null)for(var a:n.actions)if(a.getSemanticAction()==semantic)return a;throw new AssertionError("Missing notification action "+semantic);}
    private boolean read(Context c,Uri row){try(var cursor=c.getContentResolver().query(row,new String[]{"read"},null,null,null)){return cursor!=null&&cursor.moveToFirst()&&cursor.getInt(0)==1;}}
    private Intent reply(Context c,long thread,String address,String text){Intent intent=MessageActionReceiver.actionIntent(c,thread,address,1,true);Bundle input=new Bundle();input.putCharSequence(MessageActionReceiver.TEXT,text);RemoteInput.addResultsToIntent(new RemoteInput[]{new RemoteInput.Builder(MessageActionReceiver.TEXT).setLabel("Reply").build()},intent,input);return intent;}
    void run(){
        Bundle result=new Bundle();Context c=test.getTargetContext();String number="5550182080",other="5550182081",prefix="SENSE_NOTIFICATION_FIXTURE_";String saved=c.getSharedPreferences("drafts",0).getString("body:"+number,null);
        try{
            check(MessageStore.isDefault(c),"Notification suite requires SMS role");
            test.getUiAutomation().grantRuntimePermission(c.getPackageName(),android.Manifest.permission.POST_NOTIFICATIONS);
            Uri incoming=MessageStore.incoming(c,number,prefix+"incoming",1234,1);fixtures.add(incoming);
            Uri unrelated=MessageStore.incoming(c,other,prefix+"other",1234,1);fixtures.add(unrelated);
            long thread=Telephony.Threads.getOrCreateThreadId(c,number),otherThread=Telephony.Threads.getOrCreateThreadId(c,other);
            MessageNotifications.received(c,number,prefix+"incoming",1);MessageNotifications.received(c,other,prefix+"other",1);
            Notification first=awaitNotice(c,thread);var mark=action(first,Notification.Action.SEMANTIC_ACTION_MARK_AS_READ);var reply=action(first,Notification.Action.SEMANTIC_ACTION_REPLY);
            check(mark.actionIntent.isImmutable()&&!reply.actionIntent.isImmutable(),"Wrong action mutability");
            check(reply.getRemoteInputs()!=null&&reply.getRemoteInputs().length==1,"Inline reply input missing");
            check(!mark.actionIntent.equals(action(awaitNotice(c,otherThread),Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).actionIntent),"Thread action identities collide");
            check(!c.getPackageManager().getReceiverInfo(new ComponentName(c,MessageActionReceiver.class),0).exported,"Action receiver is exported");
            mark.actionIntent.send();long end=SystemClock.uptimeMillis()+6000;
            while(SystemClock.uptimeMillis()<end&&(!read(c,incoming)||notification(c,thread)!=null))SystemClock.sleep(50);
            check(read(c,incoming)&&notification(c,thread)==null&&!read(c,unrelated),"Mark read failed or touched another conversation");
            incoming=MessageStore.incoming(c,number,prefix+"new",1234,1);fixtures.add(incoming);MessageNotifications.received(c,number,prefix+"new",1);
            int[] sent={0};SmsSender.Transport intercepted=(manager,address,parts,sentCallbacks,delivered)->{check(number.equals(address)&&manager.getSubscriptionId()==1,"Reply target/SIM changed");sent[0]++;};
            MessageActionReceiver.handle(c,reply(c,thread,number,"   "),intercepted);
            check(sent[0]==0&&!read(c,incoming),"Blank reply sent or marked read");
            Intent send=reply(c,thread,number,prefix+"reply ü");send.putExtra("thread",otherThread).putExtra("address",other).putExtra("subscription",999);
            MessageActionReceiver.handle(c,send,intercepted);
            awaitGone(c,thread);
            check(sent[0]==1&&read(c,incoming)&&!read(c,unrelated)&&notification(c,thread)==null,"Inline reply queue/read/cancel failed");
            incoming=MessageStore.incoming(c,number,prefix+"failure source",1234,1);fixtures.add(incoming);MessageNotifications.received(c,number,prefix+"failure source",1);
            MessageActionReceiver.handle(c,reply(c,thread,number,prefix+"failed reply"),(manager,address,parts,callbacks,delivered)->{throw new SecurityException("Intercepted failure");});
            check((prefix+"failed reply").equals(c.getSharedPreferences("drafts",0).getString("body:"+number,null)),"Failed reply draft lost");
            check(!read(c,incoming)&&notification(c,thread)!=null,"Failed reply discarded incoming notification/unread state");
            result.putString("result","PASS: real Reply/Mark-as-read actions, private receiver, immutable read target, RemoteInput metadata, isolated threads, blank-input rejection, target/SIM binding, intercepted outgoing queue, notification cancellation and failed-reply draft recovery; no carrier send");
        }catch(Throwable e){result.putString("error",android.util.Log.getStackTraceString(e));}
        finally{
            for(Uri row:fixtures)if(row!=null)c.getContentResolver().delete(row,null,null);
            c.getContentResolver().delete(Telephony.Sms.CONTENT_URI,"address=? AND body LIKE ?",new String[]{number,prefix+"%"});
            var editor=c.getSharedPreferences("drafts",0).edit();if(saved==null)editor.remove("body:"+number);else editor.putString("body:"+number,saved);editor.apply();c.getSystemService(NotificationManager.class).cancelAll();
        }
        test.finish(result.containsKey("error")?Activity.RESULT_CANCELED:Activity.RESULT_OK,result);
    }
}
