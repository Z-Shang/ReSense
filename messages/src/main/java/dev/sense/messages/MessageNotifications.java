package dev.sense.messages;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.provider.Telephony;

final class MessageNotifications {
    static void received(Context c,String address,String body){
        received(c,address,body,android.telephony.SubscriptionManager.getDefaultSmsSubscriptionId());
    }
    static void received(Context c,String address,String body,int subscription){
        long thread=Telephony.Threads.getOrCreateThreadId(c,address);
        show(c,"thread:"+thread,MessageStore.contactName(c,address),body,new Intent(c,MessagesActivity.class).putExtra("thread",thread).putExtra("address",address).putExtra("subscription",subscription));
    }
    static void show(Context c,String tag,String title,String body,Intent intent){
        NotificationManager manager=c.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("messages","Messages",NotificationManager.IMPORTANCE_HIGH));
        if(!MessageStore.permission(c,Manifest.permission.POST_NOTIFICATIONS))return;
        PendingIntent open=PendingIntent.getActivity(c,tag.hashCode(),intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder=new Notification.Builder(c,"messages").setSmallIcon(R.drawable.msg_stat_notify_sms).setContentTitle(title).setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body)).setContentIntent(open).setAutoCancel(true).setCategory(Notification.CATEGORY_MESSAGE).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(new Notification.Builder(c,"messages").setSmallIcon(R.drawable.msg_stat_notify_sms).setContentTitle("New message").build());
        long thread=intent.getLongExtra("thread",-1);String address=intent.getStringExtra("address");
        if(tag.equals("thread:"+thread)&&thread>0&&MessageStore.isDefault(c)){
            builder.addAction(new Notification.Action.Builder(null,"Mark as read",MessageActionReceiver.pending(c,thread,address,intent.getIntExtra("subscription",-1),false)).setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).build());
            try{
                SmsSender.address(address==null?"":address);
                // A text quick reply is safe only for one-to-one threads.
                if(singleRecipient(c,thread))builder.addAction(new Notification.Action.Builder(null,"Reply",MessageActionReceiver.pending(c,thread,address,intent.getIntExtra("subscription",-1),true))
                        .addRemoteInput(new RemoteInput.Builder(MessageActionReceiver.TEXT).setLabel("Reply").build()).setAllowGeneratedReplies(true).setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).build());
            }catch(RuntimeException ignored){}
        }
        manager.notify(tag,1,builder.build());
    }
    private static boolean singleRecipient(Context context,long thread){
        try(var cursor=context.getContentResolver().query(Telephony.Threads.CONTENT_URI.buildUpon().appendQueryParameter("simple","true").build(),new String[]{"recipient_ids"},"_id=?",new String[]{Long.toString(thread)},null)){
            return cursor!=null&&cursor.moveToFirst()&&cursor.getString(0)!=null&&cursor.getString(0).trim().matches("[0-9]+");
        }catch(RuntimeException ignored){return false;}
    }
}
