package dev.sense.messages;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

final class MessagesCacheInstrumentation {
    private final Instrumentation test;
    MessagesCacheInstrumentation(Instrumentation test){this.test=test;}
    private void check(boolean value,String why){if(!value)throw new AssertionError(why);}
    void durability(boolean verify){
        Bundle result=new Bundle();Context context=test.getTargetContext();
        java.io.File directory=new java.io.File(context.getNoBackupFilesDir(),"reboot-cache-test");directory.mkdirs();
        Context isolated=new ContextWrapper(context){@Override public java.io.File getNoBackupFilesDir(){return directory;}};
        var inbox=new MessageStore.Inbox(List.of(new MessageStore.ThreadRow(42,"5550182060","Reboot fixture","Persisted across reboot",1234,1,0,false)),"");
        var history=new MessageStore.History(List.of(new MessageStore.Message(77,42,"5550182060","Persisted across reboot",1234,4,true,-1,0,false,false)),"");
        try(MessageCache cache=new MessageCache(isolated)){
            if(verify){
                check(inbox.equals(cache.inbox("")),"Inbox snapshot missing after reboot");
                check(history.equals(cache.history(42,"5550182060",201)),"Conversation snapshot missing after reboot");
                cache.clear();
            }else{cache.saveInbox(inbox);cache.saveHistory(42,"5550182060",history);}
            result.putString("result",verify?"PASS: inbox and conversation snapshots preserved across device reboot":"PASS: persistent reboot fixtures saved");
        }catch(Throwable e){result.putString("error",android.util.Log.getStackTraceString(e));}
        test.finish(result.containsKey("error")?Activity.RESULT_CANCELED:Activity.RESULT_OK,result);
    }
    void run(){
        Bundle result=new Bundle();Context context=test.getTargetContext();MessagesActivity activity=null;
        java.io.File directory=new java.io.File(context.getCacheDir(),"cache-test-"+UUID.randomUUID());directory.mkdirs();
        Context isolated=new ContextWrapper(context){@Override public java.io.File getNoBackupFilesDir(){return directory;}};
        CountDownLatch release=new CountDownLatch(1);
        try{
            var inbox=new MessageStore.Inbox(List.of(new MessageStore.ThreadRow(42,"5550182060","Cached sender","Cached preview",1234,8,2,false)),"");
            var queued=new MessageStore.Message(77,42,"5550182060","Queued message",1234,4,true,-1,0,false,false);
            var history=new MessageStore.History(List.of(queued),"");
            try(MessageCache cache=new MessageCache(isolated)){cache.saveInbox(inbox);cache.saveHistory(42,"5550182060",history);}
            try(MessageCache cache=new MessageCache(isolated)){
                check(cache.inbox("").equals(inbox),"Inbox did not survive closing/reopening cache");
                check(cache.inbox("Cached sender").rows().size()==1&&cache.inbox("missing").rows().isEmpty(),"Cached search mismatch");
                check(cache.history(42,"",201).equals(history),"Conversation metadata did not persist");
                check(cache.history(-1,"5550182060",201).equals(history),"Composer address alias missing");
                cache.saveInbox(new MessageStore.Inbox(List.of(),"SMS failure"));
                cache.saveHistory(42,"5550182060",new MessageStore.History(List.of(),"MMS failure"));
                check(cache.inbox("").equals(inbox)&&cache.history(42,"",201).equals(history),"Provider failure erased complete cache");
                cache.clear();check(cache.inbox("")==null&&cache.history(42,"",201)==null,"Access-loss cache clear failed");
                cache.getWritableDatabase().execSQL("INSERT INTO snapshots VALUES ('inbox','invalid JSON',0)");
                check(cache.inbox("")==null,"Corrupt cache did not fall back to provider loading");
            }
            MessageStore.WORK.execute(()->{try{release.await(20,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}});
            activity=(MessagesActivity)test.startActivitySync(new Intent(Intent.ACTION_SENDTO,android.net.Uri.parse("smsto:5550182060")).setPackage(context.getPackageName()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            var rowsField=MessagesActivity.class.getDeclaredField("rows");rowsField.setAccessible(true);Object rows=rowsField.get(activity);
            var messagesField=rows.getClass().getDeclaredField("messages");messagesField.setAccessible(true);
            MessagesActivity opened=activity;Throwable[] failure={null};
            test.runOnMainSync(()->{try{
                for(boolean mms:new boolean[]{false,true})for(int type:new int[]{1,2,4,5,6}){
                    var message=new MessageStore.Message(77,42,"5550182060","State preview",1234,type,true,-1,0,mms,false);
                    messagesField.set(rows,List.of(message));
                    ViewGroup line=(ViewGroup)((BaseAdapter)rows).getView(0,null,new FrameLayout(opened));View bubble=line.getChildAt(0);
                    check(Math.abs(bubble.getAlpha()-((type==4||type==6)?.55f:1f))<.001,"Wrong SMS/MMS sending opacity for type "+type);
                }
            }catch(Throwable e){failure[0]=e;}});
            if(failure[0]!=null)throw new AssertionError(failure[0]);
            result.putString("result","PASS: disk cache reopen, inbox search, conversation/address restore, provider-error retention, access-loss clearing, corrupt-cache fallback and pending/sent/failed SMS/MMS opacity; no carrier send");
        }catch(Throwable e){result.putString("error",android.util.Log.getStackTraceString(e));}
        finally{
            if(activity!=null){MessagesActivity opened=activity;test.runOnMainSync(opened::finish);}
            release.countDown();
            java.io.File[] files=directory.listFiles();if(files!=null)for(var file:files)file.delete();directory.delete();
        }
        test.finish(result.containsKey("error")?Activity.RESULT_CANCELED:Activity.RESULT_OK,result);
    }
}
