package dev.sense.phone;

import android.content.Context;
import android.provider.CallLog.Calls;

final class RecentCalls {
    static String latestNumber(Context context){
        var uri=Calls.CONTENT_URI.buildUpon().appendQueryParameter(Calls.LIMIT_PARAM_KEY,"1").build();
        try(var cursor=context.getContentResolver().query(uri,new String[]{Calls.NUMBER,Calls.NUMBER_PRESENTATION,Calls.TYPE},null,null,Calls.DATE+" DESC, "+Calls._ID+" DESC")){
            if(cursor==null)throw new IllegalStateException("Call log unavailable");
            if(!cursor.moveToFirst())return "";
            String number=cursor.getString(0);
            if(cursor.getInt(1)!=Calls.PRESENTATION_ALLOWED||cursor.getInt(2)==Calls.BLOCKED_TYPE||number==null||number.isBlank()||number.matches("-[123]")||(number.contains("@")||number.toLowerCase(java.util.Locale.ROOT).contains("%40")))return "";
            return number;
        }
    }
}
