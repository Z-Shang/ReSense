package dev.sense.messages;

import android.app.*;
import android.content.*;
import android.content.pm.ProviderInfo;
import android.database.*;
import android.net.Uri;
import android.os.*;
import android.provider.Telephony;
import android.view.*;
import android.widget.*;
import dev.sense.messages.mms.pdu.*;
import java.util.*;

/** Existing SMS/MMS, effective access transitions and provider failures; no carrier transport. */
final class MessagesInboxInstrumentation {
    private final Instrumentation test;
    MessagesInboxInstrumentation(Instrumentation test){this.test=test;}
    private void check(boolean value,String why){if(!value)throw new AssertionError(why);}
    private View find(View root,String text){if(root instanceof TextView v&&v.getText().toString().contains(text))return root;if(root instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){View found=find(group.getChildAt(i),text);if(found!=null)return found;}return null;}
    private void await(MessagesActivity activity,String label){long end=SystemClock.uptimeMillis()+10000;while(SystemClock.uptimeMillis()<end){boolean[] found={false};test.runOnMainSync(()->found[0]=find(activity.getWindow().getDecorView(),label)!=null);if(found[0])return;SystemClock.sleep(80);}throw new AssertionError("Missing inbox UI: "+label);}
    private void shell(String command)throws Exception{try(var descriptor=test.getUiAutomation().executeShellCommand(command);var input=new android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor)){input.readAllBytes();}}
    private static class FaultProvider extends ContentProvider {
        final boolean smsFails,mmsFails;
        FaultProvider(boolean smsFails,boolean mmsFails){this.smsFails=smsFails;this.mmsFails=mmsFails;}
        public boolean onCreate(){return true;}
        public Cursor query(Uri uri,String[] projection,String where,String[] args,String order){
            if("sms".equals(uri.getAuthority())){
                if(smsFails)throw new android.database.sqlite.SQLiteException("SMS fixture failure");
                MatrixCursor cursor=new MatrixCursor(MessageStore.COLUMNS);cursor.addRow(new Object[]{9001L,42L,"5550182044","Existing SMS survives MMS error",System.currentTimeMillis(),1,0,-1,0});return cursor;
            }
            if("mms".equals(uri.getAuthority())){
                if(mmsFails)throw new android.database.sqlite.SQLiteException("MMS fixture failure");
                if(uri.getPath().endsWith("/addr")){MatrixCursor c=new MatrixCursor(new String[]{"address","type"});c.addRow(new Object[]{"5550182045",137});return c;}
                if(uri.getPath().endsWith("/part")){MatrixCursor c=new MatrixCursor(new String[]{"ct","text"});c.addRow(new Object[]{"text/plain","Existing MMS survives SMS error"});return c;}
                MatrixCursor c=new MatrixCursor(new String[]{"_id","thread_id","date","msg_box","read","resp_st","m_type","sub"});c.addRow(new Object[]{1001L,43L,System.currentTimeMillis()/1000,1,0,128,132,""});return c;
            }
            throw new SecurityException("Contact lookup fixture unavailable");
        }
        public String getType(Uri u){return null;}public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    }
    private Context failing(Context context,boolean sms,boolean mms){
        FaultProvider provider=new FaultProvider(sms,mms);ProviderInfo info=new ProviderInfo();info.authority="sms;mms";provider.attachInfo(context,info);
        ContentResolver resolver=ContentResolver.wrap(provider);
        return new ContextWrapper(context){@Override public ContentResolver getContentResolver(){return resolver;}};
    }
    private static final class ProgressProvider extends FaultProvider {
        boolean smsClosed,mmsOpened;int moved;
        ProgressProvider(){super(false,false);}
        @Override public Cursor query(Uri uri,String[] projection,String where,String[] args,String order){
            if("sms".equals(uri.getAuthority())){
                MatrixCursor cursor=new MatrixCursor(MessageStore.COLUMNS){
                    @Override public boolean onMove(int oldPosition,int newPosition){moved++;return super.onMove(oldPosition,newPosition);}
                    @Override public void close(){smsClosed=true;super.close();}
                };
                for(int i=0;i<1024;i++)cursor.addRow(new Object[]{9000L+i,100L+i%128,"555018"+(i%128),"Incremental SMS "+i,2000000L-i,1,0,-1,0});
                return cursor;
            }
            if("mms".equals(uri.getAuthority()))mmsOpened=true;
            else {MatrixCursor c=new MatrixCursor(new String[]{"display_name"});c.addRow(new Object[]{"Resolved contact"});return c;}
            return super.query(uri,projection,where,args,order);
        }
    }
    private Context progressContext(Context context,ProgressProvider provider){
        ProviderInfo info=new ProviderInfo();info.authority="sms;mms;com.android.contacts";provider.attachInfo(context,info);
        ContentResolver resolver=ContentResolver.wrap(provider);
        return new ContextWrapper(context){
            @Override public ContentResolver getContentResolver(){return resolver;}
            @Override public int checkSelfPermission(String permission){return android.content.pm.PackageManager.PERMISSION_GRANTED;}
        };
    }
    private void progressChecks(Context context){
        ProgressProvider provider=new ProgressProvider();List<MessageStore.Inbox> batches=new ArrayList<>();boolean[] early={false};
        var complete=MessageStore.inbox(progressContext(context,provider),"",()->false,batch->{
            if(batches.isEmpty())early[0]=!provider.smsClosed&&!provider.mmsOpened&&batch.rows().size()==1;
            batches.add(batch);
        });
        check(early[0],"First batch waited for SMS scan/MMS/contact resolution");
        check(batches.size()>=3,"Missing intermediate transport batches");
        check(batches.get(0).rows().size()==1&&batches.get(0).rows().get(0).count()==1,"Published batch mutated during loading");
        check(complete.rows().size()==129&&complete.rows().stream().filter(r->r.count()==8).count()==128,"Incremental scan lost/duplicated conversations or counts");
        check(complete.rows().stream().allMatch(r->r.name().equals("Resolved contact")),"Contact enrichment did not finish");
        long date=Long.MAX_VALUE;for(var row:complete.rows()){check(row.date()<=date,"Final SMS/MMS ordering is not newest first");date=row.date();}
        ProgressProvider cancelledProvider=new ProgressProvider();java.util.concurrent.atomic.AtomicBoolean cancelled=new java.util.concurrent.atomic.AtomicBoolean();
        MessageStore.inbox(progressContext(context,cancelledProvider),"",cancelled::get,batch->cancelled.set(true));
        check(cancelledProvider.smsClosed&&!cancelledProvider.mmsOpened&&cancelledProvider.moved==1,"Cancelled inbox kept scanning or opened MMS");
        var filtered=MessageStore.inbox(progressContext(context,new ProgressProvider()),"Resolved contact",()->false,batch->{});
        check(filtered.rows().size()==129,"Name-only search lost conversations during enrichment");
    }
    void run(){
        Context context=test.getTargetContext();Bundle result=new Bundle();MessagesActivity activity=null;java.util.List<Uri> fixtures=new ArrayList<>();
        int oldOp=context.getSystemService(AppOpsManager.class).unsafeCheckOpNoThrow(AppOpsManager.OPSTR_READ_SMS,android.os.Process.myUid(),context.getOpPackageName());
        try{
            check(MessageStore.isDefault(context),"Inbox test requires temporary SMS role");
            for(String permission:new String[]{android.Manifest.permission.READ_SMS,android.Manifest.permission.SEND_SMS,android.Manifest.permission.RECEIVE_SMS,android.Manifest.permission.READ_PHONE_STATE,android.Manifest.permission.POST_NOTIFICATIONS})test.getUiAutomation().grantRuntimePermission(context.getPackageName(),permission);
            progressChecks(context);
            var sms=MessageStore.inbox(failing(context,false,true),"",()->false);
            check(sms.rows().size()==1&&sms.rows().get(0).body().contains("SMS survives"),"MMS error hid existing SMS");check(sms.problem().contains("MMS"),"Partial MMS read failure was hidden");
            var smsHistory=MessageStore.history(failing(context,false,true),42,"5550182044",200);check(smsHistory.rows().size()==1,"MMS error hid SMS conversation");
            var mms=MessageStore.inbox(failing(context,true,false),"",()->false);check(mms.rows().size()==1&&mms.rows().get(0).body().contains("MMS survives"),"SMS error hid existing MMS");
            var failed=MessageStore.inbox(failing(context,true,true),"",()->false);check(failed.rows().isEmpty()&&failed.problem().contains("SMS")&&failed.problem().contains("MMS"),"Provider errors were reported as an empty inbox");
            Uri smsRow=MessageStore.incoming(context,"5550182044","SENSE_ACCESS_EXISTING_SMS",System.currentTimeMillis(),1);check(smsRow!=null,"SMS seed failed");fixtures.add(smsRow);
            RetrieveConf message=new RetrieveConf();message.setFrom(new EncodedStringValue("5550182045"));PduBody body=new PduBody();PduPart part=new PduPart();part.setContentType(MmsStore.ascii("text/plain"));part.setData(MmsStore.ascii("SENSE_ACCESS_EXISTING_MMS"));body.addPart(part);message.setBody(body);fixtures.add(MmsStore.persist(context,message,1,false,UUID.randomUUID().toString()));
            activity=(MessagesActivity)test.startActivitySync(new Intent(context,MessagesActivity.class).setAction(Intent.ACTION_MAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            await(activity,"SENSE_ACCESS_EXISTING_SMS");await(activity,"SENSE_ACCESS_EXISTING_MMS");
            shell("appops set --uid dev.sense.messages READ_SMS ignore");check(!MessageStore.canReadSms(context),"Ignored SMS AppOp was mistaken for granted read access");
            MessagesActivity opened=activity;test.runOnMainSync(()->opened.onRequestPermissionsResult(2,new String[]{android.Manifest.permission.READ_SMS},new int[]{android.content.pm.PackageManager.PERMISSION_GRANTED}));
            await(activity,"Allow SMS access to see your messages");
            shell("appops set --uid dev.sense.messages READ_SMS allow");
            test.runOnMainSync(()->opened.onActivityResult(1,Activity.RESULT_OK,null));
            await(activity,"SENSE_ACCESS_EXISTING_SMS");await(activity,"SENSE_ACCESS_EXISTING_MMS");
            SystemClock.sleep(900);test.runOnMainSync(()->check(opened.hasWindowFocus(),"Role-grant callback sent the user to notification settings"));
            result.putString("result","PASS: incremental immutable SMS/MMS batches before full scan/contact resolution, cancellation, final counts/order/name search; existing SMS/MMS inbox, effective permission/AppOp gating, recovery after role callback, no notification-settings detour, SMS/MMS provider fault isolation and conversation fallback; no carrier send");
        }catch(Throwable failure){result.putString("error",android.util.Log.getStackTraceString(failure));}
        finally{
            try{shell("appops set --uid dev.sense.messages READ_SMS "+(oldOp==AppOpsManager.MODE_ALLOWED?"allow":oldOp==AppOpsManager.MODE_DEFAULT?"default":oldOp==AppOpsManager.MODE_FOREGROUND?"foreground":"ignore"));}catch(Exception ignored){}
            if(activity!=null){MessagesActivity closing=activity;test.runOnMainSync(closing::finish);}
            for(Uri uri:fixtures)context.getContentResolver().delete(uri,null,null);
        }
        test.finish(result.containsKey("error")?Activity.RESULT_CANCELED:Activity.RESULT_OK,result);
    }
}
