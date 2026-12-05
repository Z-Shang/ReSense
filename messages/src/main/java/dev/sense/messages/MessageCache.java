package dev.sense.messages;

import android.content.*;
import android.database.sqlite.*;
import org.json.*;
import java.util.*;

/** Persistent, app-private text/metadata snapshots, excluded from backup. Called only on MessageStore.WORK. */
final class MessageCache extends SQLiteOpenHelper {
    MessageCache(Context context){super(context,new java.io.File(context.getNoBackupFilesDir(),"messages-v1.db").getPath(),null,1);}
    @Override public void onCreate(SQLiteDatabase db){db.execSQL("CREATE TABLE snapshots (key TEXT PRIMARY KEY, data TEXT NOT NULL, touched INTEGER NOT NULL)");}
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){db.execSQL("DROP TABLE IF EXISTS snapshots");onCreate(db);}
    private JSONArray read(String key){
        try(var cursor=getReadableDatabase().query("snapshots",new String[]{"data"},"key=?",new String[]{key},null,null,null)){
            return cursor.moveToFirst()?new JSONArray(cursor.getString(0)):null;
        }catch(RuntimeException|JSONException ignored){return null;}
    }
    private void write(String key,JSONArray data){
        try{
            ContentValues values=new ContentValues();values.put("key",key);values.put("data",data.toString());values.put("touched",System.currentTimeMillis());
            getWritableDatabase().insertWithOnConflict("snapshots",null,values,SQLiteDatabase.CONFLICT_REPLACE);
            getWritableDatabase().execSQL("DELETE FROM snapshots WHERE key != 'inbox' AND key NOT IN (SELECT key FROM snapshots WHERE key != 'inbox' ORDER BY touched DESC LIMIT 24)");
        }catch(RuntimeException ignored){} // Cache failures never prevent provider reads or sending.
    }
    void clear(){try{getWritableDatabase().delete("snapshots",null,null);}catch(RuntimeException ignored){}}
    MessageStore.Inbox inbox(String filter){
        JSONArray data=read("inbox");if(data==null)return null;
        try{
            List<MessageStore.ThreadRow> rows=new ArrayList<>();String query=filter.toLowerCase(Locale.ROOT);
            for(int i=0;i<data.length();i++){
                JSONArray a=data.getJSONArray(i);var row=new MessageStore.ThreadRow(a.getLong(0),a.getString(1),a.getString(2),a.getString(3),a.getLong(4),a.getInt(5),a.getInt(6),a.getBoolean(7));
                if(query.isBlank()||(row.name()+" "+row.address()+" "+row.body()).toLowerCase(Locale.ROOT).contains(query))rows.add(row);
            }
            return new MessageStore.Inbox(List.copyOf(rows),"");
        }catch(JSONException ignored){return null;}
    }
    void saveInbox(MessageStore.Inbox inbox){
        if(!inbox.problem().isEmpty())return;
        JSONArray data=new JSONArray();for(var row:inbox.rows().subList(0,Math.min(1000,inbox.rows().size())))data.put(new JSONArray().put(row.id()).put(row.address()).put(row.name()).put(row.body()).put(row.date()).put(row.count()).put(row.unread()).put(row.failed()));
        write("inbox",data);
    }
    private String key(long thread,String address){return thread>0?"thread:"+thread:"address:"+SendCoordinator.key(address);}
    MessageStore.History history(long thread,String address,int limit){
        JSONArray data=read(key(thread,address));if(data==null)return null;
        try{
            List<MessageStore.Message> rows=new ArrayList<>();
            for(int i=Math.max(0,data.length()-limit);i<data.length();i++){
                JSONArray a=data.getJSONArray(i);rows.add(new MessageStore.Message(a.getLong(0),a.getLong(1),a.getString(2),a.getString(3),a.getLong(4),a.getInt(5),a.getBoolean(6),a.getInt(7),a.getInt(8),a.getBoolean(9),a.getBoolean(10)));
            }
            return new MessageStore.History(List.copyOf(rows),"");
        }catch(JSONException ignored){return null;}
    }
    void saveHistory(long thread,String address,MessageStore.History history){
        if(!history.problem().isEmpty())return;
        JSONArray data=new JSONArray();List<MessageStore.Message> rows=history.rows();
        for(var row:rows.subList(Math.max(0,rows.size()-201),rows.size()))data.put(new JSONArray().put(row.id()).put(row.thread()).put(row.address()).put(row.body()).put(row.date()).put(row.type()).put(row.read()).put(row.status()).put(row.error()).put(row.mms()).put(row.download()));
        write(key(thread,address),data);
        if(thread>0&&!address.isBlank())write(key(-1,address),data);
    }
}
