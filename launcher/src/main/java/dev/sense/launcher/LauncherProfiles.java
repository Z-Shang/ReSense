package dev.sense.launcher;

import android.content.*;
import android.content.pm.LauncherApps;
import android.os.*;
import android.os.Process;
import android.widget.Toast;
import java.util.*;

/** Only the current user and accessible managed profiles; never exposes Private Space. */
final class LauncherProfiles {
    record Profile(UserHandle user,long serial,boolean work,boolean paused){}
    static long currentSerial(Context context){return context.getSystemService(UserManager.class).getSerialNumberForUser(Process.myUserHandle());}
    static List<Profile> list(Context context){
        var users=context.getSystemService(UserManager.class);var launcher=context.getSystemService(LauncherApps.class);
        var result=new ArrayList<Profile>();result.add(new Profile(Process.myUserHandle(),currentSerial(context),false,false));
        for(UserHandle user:launcher.getProfiles()){
            if(user.equals(Process.myUserHandle()))continue;
            try{
                var info=launcher.getLauncherUserInfo(user);
                if(info!=null&&UserManager.USER_TYPE_PROFILE_MANAGED.equals(info.getUserType()))result.add(new Profile(user,users.getSerialNumberForUser(user),true,users.isQuietModeEnabled(user)));
            }catch(SecurityException ignored){}
        }
        return List.copyOf(result);
    }
    static UserHandle user(Context context,long serial){
        for(var profile:list(context))if(profile.serial()==serial)return profile.user();return null;
    }
    static boolean paused(Context context,UserHandle user){return !user.equals(Process.myUserHandle())&&context.getSystemService(UserManager.class).isQuietModeEnabled(user);}
    static void setPaused(Context context,UserHandle user,boolean paused){
        try{context.getSystemService(UserManager.class).requestQuietModeEnabled(paused,user);}
        catch(SecurityException|IllegalArgumentException error){Toast.makeText(context,"Use Sense as your default Home app to manage work apps",Toast.LENGTH_LONG).show();}
    }
    static java.util.List<android.appwidget.AppWidgetProviderInfo> widgets(Context context){
        var manager=android.appwidget.AppWidgetManager.getInstance(context);var result=new ArrayList<android.appwidget.AppWidgetProviderInfo>();
        for(var profile:list(context))if(!profile.paused())try{result.addAll(manager.getInstalledProvidersForProfile(profile.user()));}catch(SecurityException ignored){}
        return result;
    }
}
