package dev.sense.launcher;

import android.content.*;
import android.graphics.drawable.Drawable;
import android.os.*;
import android.os.Process;
import java.text.Collator;
import java.util.*;
import java.util.concurrent.Executors;

/** Process cache; package/locale changes rebuild labels and icons off the UI thread. */
final class AppCatalog {
    record Entry(ComponentName component,String label,Drawable.ConstantState icon,String section,UserHandle user,long serial,boolean work,boolean paused) {
        Entry(ComponentName component,String label,Drawable.ConstantState icon,String section){this(component,label,icon,section,Process.myUserHandle(),-1,false,false);}
        String key(){return user.equals(Process.myUserHandle())?component.flattenToString():serial+"|"+component.flattenToString();}
        Drawable drawable(Context context){return icon==null ? context.getPackageManager().getDefaultActivityIcon() : icon.newDrawable(context.getResources()).mutate();}
    }
    private static AppCatalog instance;
    static synchronized AppCatalog get(Context context){if(instance==null)instance=new AppCatalog(context.getApplicationContext());return instance;}
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final java.util.concurrent.ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Set<Runnable> listeners=new HashSet<>();
    private List<Entry> entries=List.of();
    private boolean loaded,loading,dirty=true;
    private int revision;
    private final Runnable refresh=this::ensureLoaded;
    private final BroadcastReceiver changes=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            // An update removes the old APK before adding its replacement. Keep
            // the last good catalog until ADDED/REPLACED, avoiding a transient gap.
            if(Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction()) && intent.getBooleanExtra(Intent.EXTRA_REPLACING,false))return;
            dirty=true;revision++;main.removeCallbacks(refresh);main.postDelayed(refresh,150);}
    };
    private final android.content.pm.LauncherApps.Callback profileChanges=new android.content.pm.LauncherApps.Callback(){
        private void changed(){dirty=true;revision++;main.removeCallbacks(refresh);main.postDelayed(refresh,150);}
        public void onPackageAdded(String name,UserHandle user){changed();}
        public void onPackageRemoved(String name,UserHandle user){changed();}
        public void onPackageChanged(String name,UserHandle user){changed();}
        public void onPackagesAvailable(String[] names,UserHandle user,boolean replacing){changed();}
        public void onPackagesUnavailable(String[] names,UserHandle user,boolean replacing){if(!replacing)changed();}
        public void onPackagesSuspended(String[] names,UserHandle user){changed();}
        public void onPackagesUnsuspended(String[] names,UserHandle user){changed();}
    };
    private AppCatalog(Context context){
        this.context=context;
        context.getSystemService(android.content.pm.LauncherApps.class).registerCallback(profileChanges,main);
        IntentFilter profiles=new IntentFilter();
        for(String action:new String[]{Intent.ACTION_MANAGED_PROFILE_ADDED,Intent.ACTION_MANAGED_PROFILE_REMOVED,Intent.ACTION_MANAGED_PROFILE_AVAILABLE,Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE,Intent.ACTION_MANAGED_PROFILE_UNLOCKED})profiles.addAction(action);
        context.registerReceiver(changes,profiles,Context.RECEIVER_EXPORTED);
        IntentFilter packages=new IntentFilter();packages.addDataScheme("package");
        for(String action:new String[]{Intent.ACTION_PACKAGE_ADDED,Intent.ACTION_PACKAGE_REMOVED,Intent.ACTION_PACKAGE_CHANGED,Intent.ACTION_PACKAGE_REPLACED})packages.addAction(action);
        context.registerReceiver(changes,packages,Context.RECEIVER_NOT_EXPORTED);
        IntentFilter configuration=new IntentFilter();configuration.addAction(Intent.ACTION_LOCALE_CHANGED);configuration.addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_AVAILABLE);configuration.addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_UNAVAILABLE);
        context.registerReceiver(changes,configuration,Context.RECEIVER_NOT_EXPORTED);
    }
    List<Entry> entries(){return entries;}
    Entry find(ComponentName component,long serial){for(var entry:entries)if(entry.component().equals(component)&&entry.serial()==serial)return entry;return null;}
    boolean loaded(){return loaded;}
    void addListener(Runnable listener){listeners.add(listener);ensureLoaded();}
    void removeListener(Runnable listener){listeners.remove(listener);}
    void ensureLoaded(){
        if(loading || !dirty)return;
        loading=true;dirty=false;int requestedRevision=revision;
        worker.execute(()->{
            List<Entry> result=new ArrayList<>();
            try{
                var launcher=context.getSystemService(android.content.pm.LauncherApps.class);
                Set<String> seen=new HashSet<>();
                for(var profile:LauncherProfiles.list(context)){
                    try{
                        for(var app:launcher.getActivityList(null,profile.user())){
                            ComponentName component=app.getComponentName();
                            if(!seen.add(profile.serial()+"|"+component.flattenToString()))continue;
                            String label=app.getLabel().toString();Drawable icon=app.getBadgedIcon(0);
                            String section=label.isBlank()?"#":label.substring(0,label.offsetByCodePoints(0,1)).toUpperCase(Locale.getDefault());
                            if(!Character.isLetter(section.codePointAt(0)))section="#";
                            result.add(new Entry(component,label,icon.getConstantState(),section,profile.user(),profile.serial(),profile.work(),profile.paused()));
                        }
                    }catch(RuntimeException ignored){} // A profile may disappear or lock mid-scan.
                }
                Collator alphabet=Collator.getInstance();result.sort((a,b)->{int compare=alphabet.compare(a.label(),b.label());return compare!=0?compare:a.key().compareTo(b.key());});
                main.post(()->{
                    loading=false;
                    if(requestedRevision!=revision){dirty=true;ensureLoaded();return;}
                    entries=List.copyOf(result);loaded=true;
                    for(Runnable listener:List.copyOf(listeners))listener.run();
                });
            }catch(RuntimeException exception){main.post(()->{loading=false;dirty=true;android.util.Log.w("SenseApps","Cannot refresh app catalog",exception);});}
        });
    }
}
