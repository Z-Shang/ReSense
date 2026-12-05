package dev.sense.messages;

import android.Manifest;
import android.app.PendingIntent;
import android.appwidget.*;
import android.content.*;
import android.database.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.text.*;
import android.text.style.StyleSpan;
import android.text.format.DateUtils;
import android.view.View;
import android.widget.RemoteViews;
import android.util.SizeF;
import android.util.TypedValue;
import java.util.*;
import java.util.concurrent.*;

/** Stock Messages artwork with native collections; does not require Rosie/Fusion at runtime. */
public class MessagesWidgetProvider extends AppWidgetProvider {
    static int cardLimit(Context context){return Math.max(1,Math.min(50,context.getSharedPreferences("settings",0).getInt("widget_card_count",10)));}
    static void setCardLimit(Context context,int count){context.getSharedPreferences("settings",0).edit().putInt("widget_card_count",Math.max(1,Math.min(50,count))).apply();refresh(context);}
    private static final String REFRESH="dev.sense.messages.REFRESH_WIDGETS";
    private static final ExecutorService WORK=Executors.newSingleThreadExecutor();
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static ContentObserver observer;
    private static Runnable changed;
    @Override public void onUpdate(Context context,AppWidgetManager manager,int[] ids){updateAsync(context);}
    @Override public void onAppWidgetOptionsChanged(Context context,AppWidgetManager manager,int id,Bundle options){updateAsync(context);}
    @Override public void onReceive(Context context,Intent intent){if(REFRESH.equals(intent.getAction()))updateAsync(context);else super.onReceive(context,intent);}
    private void updateAsync(Context context){
        PendingResult result=goAsync();Context app=context.getApplicationContext();
        WORK.execute(()->{try{observe(app);updateAll(app);}finally{if(result!=null)result.finish();}});
    }
    static void refresh(Context context){context.sendBroadcast(new Intent(context,MessagesWidgetProvider.class).setAction(REFRESH));}
    static synchronized void observe(Context context){
        if(observer!=null||!MessageStore.permission(context,Manifest.permission.READ_SMS))return;
        Context app=context.getApplicationContext();
        changed=()->refresh(app);
        ContentObserver candidate=new ContentObserver(MAIN){@Override public void onChange(boolean self){MAIN.removeCallbacks(changed);MAIN.postDelayed(changed,250);}};
        try{
            app.getContentResolver().registerContentObserver(Telephony.Sms.CONTENT_URI,true,candidate);
            app.getContentResolver().registerContentObserver(Telephony.Mms.CONTENT_URI,true,candidate);
            app.getContentResolver().registerContentObserver(Telephony.MmsSms.CONTENT_URI,true,candidate);
            observer=candidate;
        }catch(SecurityException denied){app.getContentResolver().unregisterContentObserver(candidate);}
    }
    static int[] ids(Context context){
        AppWidgetManager manager=AppWidgetManager.getInstance(context);
        return java.util.stream.Stream.of(MessagesWidgetProvider.class,MessagesSummaryWidgetProvider.class,MessagesCardWidgetProvider.class)
                .flatMapToInt(type->Arrays.stream(manager.getAppWidgetIds(new ComponentName(context,type)))).toArray();
    }
    static void updateAll(Context context){
        int[] widgets=ids(context);if(widgets.length==0)return;
        java.util.List<MessageStore.ThreadRow> rows=java.util.List.of();String empty="No messages";
        if(MessageStore.canReadSms(context)){
            try{MessageStore.Inbox inbox=MessageStore.inbox(context,"",()->false);rows=inbox.rows();if(!inbox.problem().isEmpty())empty=inbox.problem();}catch(RuntimeException unavailable){empty="Messages unavailable · Tap to open";}
        }else empty="Open Messages to enable SMS access";
        AppWidgetManager manager=AppWidgetManager.getInstance(context);
        for(int id:widgets){
            AppWidgetProviderInfo info=manager.getAppWidgetInfo(id);if(info==null)continue;
            String name=info.provider.getClassName();String style=name.contains("Card")?"card":name.contains("Summary")?"summary":"list";
            try{manager.updateAppWidget(id,render(context,id,style,rows,empty));}
            catch(RuntimeException error){android.util.Log.w("SenseMessages","Cannot update Messages widget",error);}
        }
    }
    static RemoteViews render(Context context,int id,String style,java.util.List<MessageStore.ThreadRow> rows,String empty){
        if(style.equals("card")){
            Bundle options=AppWidgetManager.getInstance(context).getAppWidgetOptions(id);
            ArrayList<SizeF> sizes=options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES,SizeF.class);
            if(sizes==null||sizes.isEmpty())sizes=new ArrayList<>(java.util.List.of(new SizeF(
                    Math.max(1,options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,320)),
                    Math.max(1,options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,400)))));
            Map<SizeF,RemoteViews> layouts=new LinkedHashMap<>();
            for(SizeF size:sizes){
                if(!Float.isFinite(size.getWidth())||!Float.isFinite(size.getHeight())||size.getWidth()<=0||size.getHeight()<=0)continue;
                layouts.put(size,renderAtSize(context,id,style,rows,empty,size));
                if(layouts.size()==16)break;
            }
            if(!layouts.isEmpty())return new RemoteViews(layouts);
        }
        return renderAtSize(context,id,style,rows,empty,null);
    }
    private static RemoteViews renderAtSize(Context context,int id,String style,java.util.List<MessageStore.ThreadRow> rows,String empty,SizeF size){
        boolean cards=style.equals("card"),summary=style.equals("summary");
        boolean emptyCards=cards&&rows.isEmpty();
        RemoteViews widget=new RemoteViews(context.getPackageName(),emptyCards?R.layout.messages_widget_cards_empty:cards?R.layout.messages_widget_cards:R.layout.messages_widget);
        if(cards)widget.setViewVisibility(R.id.widget_footer_shadow,View.GONE);
        // The ROM sprite is 494x491, not a stretchable/nine-patch panel.
        // StackView reserves 10% on each axis and adds a 4dp frame on each side.
        float cardWidth=size==null?0:Math.max(1,Math.min(size.getWidth()*.9f-8,Math.max(1,(size.getHeight()-48)*.9f-8)*494f/491f));
        if(cards&&size!=null)sizeCard(widget,R.id.widget_empty,cardWidth);
        widget.setTextViewText(R.id.widget_empty,empty);if(!emptyCards)widget.setEmptyView(R.id.widget_list,R.id.widget_empty);
        PendingIntent inbox=PendingIntent.getActivity(context,id,new Intent(context,MessagesActivity.class).setAction("dev.sense.messages.INBOX."+id),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        PendingIntent compose=PendingIntent.getActivity(context,id,new Intent(Intent.ACTION_SENDTO,Uri.parse("smsto:")).setClass(context,MessagesActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        widget.setOnClickPendingIntent(R.id.widget_empty,inbox);widget.setOnClickPendingIntent(R.id.widget_inbox,inbox);widget.setOnClickPendingIntent(R.id.widget_compose,compose);
        if(!cards)widget.setOnClickPendingIntent(R.id.widget_header,inbox);
        int unread=rows.stream().mapToInt(MessageStore.ThreadRow::unread).sum();
        widget.setTextViewText(R.id.widget_unread,unread>99?"99+":Integer.toString(unread));widget.setViewVisibility(R.id.widget_unread,unread>0?View.VISIBLE:View.GONE);
        if(emptyCards)return widget;
        // Only this explicit Activity can receive collection fill-in extras.
        PendingIntent open=PendingIntent.getActivity(context,id,new Intent(context,MessagesActivity.class).setAction("dev.sense.messages.THREAD."+id),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_MUTABLE);
        widget.setPendingIntentTemplate(R.id.widget_list,open);
        RemoteViews.RemoteCollectionItems.Builder collection=new RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1);
        int count=Math.min(rows.size(),cards?cardLimit(context):20);
        for(int i=0;i<count;i++){
            MessageStore.ThreadRow row=rows.get(i);
            RemoteViews item=new RemoteViews(context.getPackageName(),cards?R.layout.messages_widget_card:summary?R.layout.messages_widget_summary_row:R.layout.messages_widget_row);
            if(cards&&size!=null)sizeCard(item,R.id.widget_row,cardWidth);
            SpannableString name=new SpannableString(snippet(row.name(),80));if(row.unread()>0)name.setSpan(new StyleSpan(Typeface.BOLD),0,name.length(),0);
            item.setTextViewText(R.id.widget_name,name);
            item.setTextViewText(R.id.widget_time,DateUtils.getRelativeTimeSpanString(row.date(),System.currentTimeMillis(),DateUtils.MINUTE_IN_MILLIS));
            item.setTextViewText(R.id.widget_body,snippet(row.body(),cards?1200:summary?300:180));
            Bitmap photo=photo(context,row.address());if(photo!=null)item.setImageViewBitmap(R.id.widget_photo,photo);
            Intent thread=new Intent().putExtra("thread",row.id()).putExtra("address",row.address());item.setOnClickFillInIntent(R.id.widget_row,thread);
            if(cards){item.setTextViewText(R.id.widget_position,(i+1)+" / "+count);item.setOnClickFillInIntent(R.id.widget_reply,thread);}
            collection.addItem(row.id(),item);
        }
        widget.setRemoteAdapter(R.id.widget_list,collection.build());
        return widget;
    }
    private static void sizeCard(RemoteViews views,int id,float width){
        views.setViewLayoutWidth(id,width,TypedValue.COMPLEX_UNIT_DIP);
        views.setViewLayoutHeight(id,width*491f/494f,TypedValue.COMPLEX_UNIT_DIP);
    }
    private static String snippet(String text,int limit){
        int end=text.offsetByCodePoints(0,Math.min(text.codePointCount(0,text.length()),limit));
        return end==text.length()?text:text.substring(0,end)+"…";
    }
    private static Bitmap photo(Context context,String number){
        if(!MessageStore.permission(context,Manifest.permission.READ_CONTACTS)||number.isBlank())return null;
        try(Cursor cursor=context.getContentResolver().query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI,Uri.encode(number)),new String[]{ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI},null,null,null)){
            if(cursor==null||!cursor.moveToFirst()||cursor.isNull(0))return null;
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.getContentResolver(),Uri.parse(cursor.getString(0))),(decoder,info,source)->{
                float scale=Math.min(1,96f/Math.max(info.getSize().getWidth(),info.getSize().getHeight()));
                decoder.setTargetSize(Math.max(1,Math.round(info.getSize().getWidth()*scale)),Math.max(1,Math.round(info.getSize().getHeight()*scale)));decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
        }catch(Exception unavailable){return null;}
    }
}
