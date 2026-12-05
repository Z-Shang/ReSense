package dev.sense.messages;

import android.Manifest;
import android.app.role.RoleManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.*;
import java.util.*;
import java.util.concurrent.*;

/** System SMS provider access. All queries and contact lookups run on the worker. */
final class MessageStore {
    static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    static final ExecutorService EVENTS = Executors.newSingleThreadExecutor();
    record Message(long id,long thread,String address,String body,long date,int type,boolean read,int status,int error,boolean mms,boolean download) {}
    record ThreadRow(long id,String address,String name,String body,long date,int count,int unread,boolean failed) {}
    record Inbox(List<ThreadRow> rows,String problem) {}
    record History(List<Message> rows,String problem) {}
    static boolean permission(Context c,String permission){return c.checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED;}
    static boolean canReadSms(Context c){
        if(!permission(c,Manifest.permission.READ_SMS))return false;
        android.app.AppOpsManager ops=c.getSystemService(android.app.AppOpsManager.class);
        int mode=ops.unsafeCheckOpNoThrow(android.app.AppOpsManager.OPSTR_READ_SMS,android.os.Process.myUid(),c.getOpPackageName());
        return mode!=android.app.AppOpsManager.MODE_IGNORED&&mode!=android.app.AppOpsManager.MODE_ERRORED;
    }
    static boolean isDefault(Context c){RoleManager role=c.getSystemService(RoleManager.class);return role!=null&&role.isRoleHeld(RoleManager.ROLE_SMS);}
    static String value(Cursor c,int index){String s=c.getString(index);return s==null?"":s;}
    static final String[] COLUMNS={"_id","thread_id","address","body","date","type","read","status","error_code"};
    static Message row(Cursor c){return new Message(c.getLong(0),c.getLong(1),value(c,2),value(c,3),c.getLong(4),c.getInt(5),c.getInt(6)!=0,c.getInt(7),c.getInt(8),false,false);}
    static List<ThreadRow> threads(Context context,String filter){return threads(context,filter,()->false);}
    static List<ThreadRow> threads(Context context,String filter,java.util.function.BooleanSupplier cancelled){return inbox(context,filter,cancelled).rows();}
    static Inbox inbox(Context context,String filter,java.util.function.BooleanSupplier cancelled){return inbox(context,filter,cancelled,null);}
    static Inbox inbox(Context context,String filter,java.util.function.BooleanSupplier cancelled,java.util.function.Consumer<Inbox> progress){
        InboxScan scan=new InboxScan(context,filter,cancelled,progress);
        try(Cursor c=context.getContentResolver().query(Telephony.Sms.CONTENT_URI,COLUMNS,"type != ?",new String[]{"3"},"date DESC, _id DESC")){
            if(c==null)throw new IllegalStateException("SMS provider returned no cursor");
            while(!cancelled.getAsBoolean()&&c.moveToNext()){scan.add(row(c));scan.publish(false);}
        }catch(RuntimeException unavailable){scan.failures.add("SMS");android.util.Log.w("SenseMessages","Could not read SMS history",unavailable);}
        if(cancelled.getAsBoolean())return new Inbox(List.of(),"");
        scan.publish(true); // Show SMS before opening the potentially expensive MMS provider.
        try{MmsStore.forEachMessage(context,-1,cancelled,m->{scan.add(m);scan.publish(false);});}
        catch(RuntimeException unavailable){scan.failures.add("MMS");android.util.Log.w("SenseMessages","Could not read MMS history",unavailable);}
        if(cancelled.getAsBoolean())return new Inbox(List.of(),"");
        scan.publish(true);
        // Resolve names after showing sender addresses; contact lookups must not
        // hold the entire inbox behind a slow contacts provider.
        for(Message m:scan.latest.values()){
            if(cancelled.getAsBoolean())return new Inbox(List.of(),"");
            if(!scan.names.containsKey(m.address()))scan.names.put(m.address(),contactName(context,m.address()));
            scan.publish(false);
        }
        return scan.snapshot();
    }
    private static final class InboxScan {
        final Context context;final String query;final java.util.function.BooleanSupplier cancelled;
        final java.util.function.Consumer<Inbox> progress;
        final List<String> failures=new ArrayList<>();
        final Map<Long,Message> latest=new LinkedHashMap<>();final Map<Long,int[]> totals=new HashMap<>();
        final Map<String,String> names=new HashMap<>();long lastPublish;boolean published;
        InboxScan(Context context,String filter,java.util.function.BooleanSupplier cancelled,java.util.function.Consumer<Inbox> progress){this.context=context;this.query=filter.toLowerCase(Locale.ROOT);this.cancelled=cancelled;this.progress=progress;}
        void add(Message m){
            Message old=latest.get(m.thread());if(old==null||m.date()>old.date())latest.put(m.thread(),m);
            int[] counts=totals.computeIfAbsent(m.thread(),k->new int[2]);counts[0]++;if(!m.read()&&m.type()==1)counts[1]++;
        }
        void publish(boolean force){
            if(progress==null||cancelled.getAsBoolean())return;
            long now=android.os.SystemClock.uptimeMillis();
            if(!force&&published&&now-lastPublish<100)return;
            progress.accept(snapshot());published=true;lastPublish=now;
        }
        Inbox snapshot(){
            List<ThreadRow> result=new ArrayList<>();
            for(Message m:latest.values()){
                String name=names.getOrDefault(m.address(),m.address().isEmpty()?"Unknown sender":m.address());
                if(!query.isBlank()&&!(name+" "+m.address()+" "+m.body()).toLowerCase(Locale.ROOT).contains(query))continue;
                int[] counts=totals.get(m.thread());result.add(new ThreadRow(m.thread(),m.address(),name,m.body(),m.date(),counts[0],counts[1],m.type()==5));
            }
            result.sort(java.util.Comparator.comparingLong(ThreadRow::date).reversed());
            return new Inbox(List.copyOf(result),failures.isEmpty()?"":String.join(" and ",failures)+" history could not be read · tap to retry");
        }
    }
    static List<Message> conversation(Context c,long thread,String address,int limit){return history(c,thread,address,limit).rows();}
    static History history(Context c,long thread,String address,int limit){
        List<String> failures=new ArrayList<>();
        List<Message> rows=new ArrayList<>();String where=thread>0?"thread_id = ?":"address = ?";String arg=thread>0?Long.toString(thread):SendCoordinator.key(address);
        try(Cursor cursor=c.getContentResolver().query(Telephony.Sms.CONTENT_URI,COLUMNS,where+" AND type != ?",new String[]{arg,"3"},"date DESC, _id DESC")){
            if(cursor==null)throw new IllegalStateException("SMS provider returned no cursor");
            while(cursor.moveToNext()&&rows.size()<limit)rows.add(row(cursor));
        }catch(RuntimeException unavailable){failures.add("SMS");android.util.Log.w("SenseMessages","Could not read SMS conversation",unavailable);}
        List<Message> multimedia;
        try{multimedia=MmsStore.messages(c,thread);}
        catch(RuntimeException unavailable){multimedia=List.of();failures.add("MMS");android.util.Log.w("SenseMessages","Could not read MMS conversation",unavailable);}
        for(var m:multimedia)if(thread>0||android.telephony.PhoneNumberUtils.compare(m.address(),address))rows.add(m);
        rows.sort(java.util.Comparator.comparingLong(Message::date).thenComparingLong(Message::id));if(rows.size()>limit)rows=new ArrayList<>(rows.subList(rows.size()-limit,rows.size()));return new History(rows,failures.isEmpty()?"":String.join(" and ",failures)+" history could not be read · tap to retry");
    }
    static String contactName(Context c,String address){
        if(permission(c,Manifest.permission.READ_CONTACTS)&&!address.isEmpty())try(Cursor rows=c.getContentResolver().query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI,Uri.encode(address)),new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME},null,null,null)){
            if(rows!=null&&rows.moveToFirst())return value(rows,0);
        }catch(RuntimeException ignored){}
        return address.isEmpty()?"Unknown sender":address;
    }
    static void markRead(Context c,long thread){
        if(!isDefault(c)||thread<=0)return;
        ContentValues values=new ContentValues();values.put("read",1);values.put("seen",1);
        c.getContentResolver().update(Telephony.Sms.CONTENT_URI,values,"thread_id = ? AND read = 0",new String[]{Long.toString(thread)});
        c.getContentResolver().update(Telephony.Mms.CONTENT_URI,values,"thread_id = ? AND read = 0",new String[]{Long.toString(thread)});
        c.getSystemService(android.app.NotificationManager.class).cancel("thread:"+thread,1);
    }
    static Uri incoming(Context c,String address,String body,long sent,int subscription){
        if(!isDefault(c))return null;
        ContentValues values=new ContentValues();values.put("address",address);values.put("body",body);values.put("date",System.currentTimeMillis());values.put("date_sent",sent);values.put("read",0);values.put("seen",0);values.put("type",1);values.put("sub_id",subscription);
        values.put("thread_id",Telephony.Threads.getOrCreateThreadId(c,address));
        Uri saved=c.getContentResolver().insert(Telephony.Sms.Inbox.CONTENT_URI,values);MessagesWidgetProvider.refresh(c);return saved;
    }
    static void update(Context c,long id,int type,int status){
        if(!isDefault(c))return;ContentValues v=new ContentValues();v.put("type",type);v.put("status",status);
        c.getContentResolver().update(ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI,id),v,null,null);MessagesWidgetProvider.refresh(c);
    }
}
