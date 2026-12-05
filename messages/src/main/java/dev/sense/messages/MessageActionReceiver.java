package dev.sense.messages;

import android.app.*;
import android.content.*;
import android.net.Uri;

/** Explicit private notification actions; only inline reply requires a mutable PendingIntent. */
public final class MessageActionReceiver extends BroadcastReceiver {
    static final String TEXT="sense_reply_text",REPLY="dev.sense.messages.REPLY",READ="dev.sense.messages.MARK_READ";
    static PendingIntent pending(Context c,long thread,String address,int subscription,boolean reply){
        return PendingIntent.getBroadcast(c,0,actionIntent(c,thread,address,subscription,reply),PendingIntent.FLAG_UPDATE_CURRENT|(reply?PendingIntent.FLAG_MUTABLE:PendingIntent.FLAG_IMMUTABLE));
    }
    static Intent actionIntent(Context c,long thread,String address,int subscription,boolean reply){
        Uri data=new Uri.Builder().scheme("sense-message").authority(reply?"reply":"read").appendPath(Long.toString(thread)).appendPath(address==null?"":address).appendQueryParameter("subscription",Integer.toString(subscription)).build();
        return new Intent(c,MessageActionReceiver.class).setAction(reply?REPLY:READ).setData(data);
    }
    @Override public void onReceive(Context context,Intent intent){
        if(intent==null||(!READ.equals(intent.getAction())&&!REPLY.equals(intent.getAction())))return;
        PendingResult pending=goAsync();Context app=context.getApplicationContext();
        MessageStore.EVENTS.execute(()->{try{handle(app,intent,SmsSender.RADIO);}finally{pending.finish();}});
    }
    static void handle(Context context,Intent intent,SmsSender.Transport transport){
        Uri data=intent.getData();long thread;String address;int subscription;
        try{
            if(data==null||!"sense-message".equals(data.getScheme())||!(REPLY.equals(intent.getAction())?"reply":"read").equals(data.getHost()))return;
            var path=data.getPathSegments();thread=Long.parseLong(path.get(0));address=path.size()>1?path.get(1):"";subscription=Integer.parseInt(data.getQueryParameter("subscription"));
        }catch(RuntimeException invalid){return;}
        if(thread<=0||!MessageStore.isDefault(context)||!MessageStore.canReadSms(context))return;
        String text=null;
        try{
            if(READ.equals(intent.getAction())){MessageStore.markRead(context,thread);MessagesWidgetProvider.refresh(context);return;}
            if(!REPLY.equals(intent.getAction()))return;
            var results=RemoteInput.getResultsFromIntent(intent);CharSequence input=results==null?null:results.getCharSequence(TEXT);
            if(input==null||input.toString().isBlank())return;text=input.toString();
            // Reject changed/mismatched thread targets before any carrier dispatch.
            String number=SmsSender.address(address==null?"":address);
            if(android.provider.Telephony.Threads.getOrCreateThreadId(context,number)!=thread)throw new IllegalArgumentException("Conversation target changed");
            if(!android.telephony.SubscriptionManager.isValidSubscriptionId(subscription))subscription=android.telephony.SubscriptionManager.getDefaultSmsSubscriptionId();
            SmsSender.send(context,number,text,subscription,transport);
            MessageStore.markRead(context,thread);MessagesWidgetProvider.refresh(context);
        }catch(RuntimeException error){
            if(text!=null&&address!=null){
                context.getSharedPreferences("drafts",0).edit().putString("body:"+SendCoordinator.key(address),text).apply();
                MessageNotifications.show(context,"thread:"+thread,"Reply not sent","Tap to review your reply and SMS/SIM access.",new Intent(context,MessagesActivity.class).setAction(Intent.ACTION_SENDTO).setData(Uri.fromParts("smsto",address,null)).putExtra("thread",thread).putExtra("address",address).putExtra("sms_body",text).putExtra("subscription",subscription));
            }
        }
    }
}
