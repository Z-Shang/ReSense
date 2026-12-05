package dev.sense.launcher;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Uses only the managed profile and fixture created by test_launcher_profiles.py. */
final class ProfilesInstrumentation {
    private static final String PACKAGE="dev.sense.launcher.profiletest.fixture";
    private final Instrumentation test;private MainActivity activity;private AppCatalog catalog;
    ProfilesInstrumentation(Instrumentation test){this.test=test;}
    private void check(boolean value,String why){if(!value)throw new AssertionError(why);}
    private void main(Runnable action){Throwable[] error={null};test.runOnMainSync(()->{try{action.run();}catch(Throwable e){error[0]=e;}});if(error[0]!=null)throw new AssertionError(error[0]);}
    private void await(BooleanSupplier condition,String why)throws Exception{for(int i=0;i<200;i++){boolean[] ready={false};main(()->ready[0]=condition.getAsBoolean());if(ready[0])return;Thread.sleep(60);}throw new AssertionError(why);}
    private String shell(String command)throws Exception{try(var stream=new ParcelFileDescriptor.AutoCloseInputStream(test.getUiAutomation().executeShellCommand(command))){return new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);}}
    private AppCatalog.Entry entry(boolean work){return catalog.entries().stream().filter(a->a.component().getPackageName().equals(PACKAGE)&&a.work()==work).findFirst().orElse(null);}
    private View text(View root,String value){if(!root.isShown())return null;if(root instanceof TextView label&&value.contentEquals(label.getText()))return root;if(root instanceof android.view.ViewGroup group)for(int i=0;i<group.getChildCount();i++){View found=text(group.getChildAt(i),value);if(found!=null)return found;}return null;}
    private View text(String value){return text(activity.getWindow().getDecorView(),value);}
    private View tag(View root,Object value){if(value.equals(root.getTag())&&root.isShown())return root;if(root instanceof android.view.ViewGroup group)for(int i=0;i<group.getChildCount();i++){View found=tag(group.getChildAt(i),value);if(found!=null)return found;}return null;}
    private <T>T find(View root,Class<T> type){if(type.isInstance(root))return type.cast(root);if(root instanceof android.view.ViewGroup group)for(int i=0;i<group.getChildCount();i++){T found=find(group.getChildAt(i),type);if(found!=null)return found;}return null;}
    private void showFixture(boolean work)throws Exception{
        main(()->{var viewport=find(activity.getWindow().getDecorView(),DrawerAppViewport.class);if(viewport!=null){var apps=catalog.entries().stream().filter(a->a.work()==work&&!a.paused()).toList();viewport.jumpTo(apps.indexOf(entry(work)));}});
        await(()->tag(activity.getWindow().getDecorView(),work?entry(true).key():entry(false).component())!=null,"Fixture icon missing from selected profile");
    }
    private void selectWork(){View toggle=activity.getWindow().getDecorView().findViewWithTag("drawer_profile");check(toggle!=null,"Profile toggle missing");if(!toggle.isSelected())toggle.performClick();}
    private void compactBar(boolean hasWork){
        var bar=find(activity.getWindow().getDecorView(),DrawerTabBar.class);check(bar!=null,"Bottom drawer controls missing");
        View first=bar.findViewWithTag("drawer_frequent"),second=bar.findViewWithTag("drawer_all"),profile=bar.findViewWithTag("drawer_profile");
        check(first instanceof TextView&&((TextView)first).getText().length()==0&&second instanceof TextView&&((TextView)second).getText().length()==0,"View selectors still have labels");
        check(first.getWidth()>0&&second.getLeft()>=first.getRight()&&second.getLeft()-first.getRight()<=12*activity.getResources().getDisplayMetrics().density,"Left selectors are not adjacent");
        check(first.getLeft()<=8*activity.getResources().getDisplayMetrics().density,"View selectors not left aligned");
        if(hasWork){check(profile instanceof TextView&&((TextView)profile).getText().length()==0,"Profile toggle has a label");check(bar.getWidth()-profile.getRight()<=8*activity.getResources().getDisplayMetrics().density&&profile.getLeft()>second.getRight(),"Profile toggle not right aligned");}
        else check(profile==null,"Profile toggle shown with no Work profile");
    }
    private void foreground(){Intent intent=new Intent(test.getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);if(activity==null)activity=(MainActivity)test.startActivitySync(intent);else main(()->activity.startActivity(intent));}
    private void badges(AppCatalog.Entry personal,AppCatalog.Entry work){
        Bitmap a=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888),b=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888);
        var first=personal.drawable(activity);var second=work.drawable(activity);first.setBounds(0,0,96,96);second.setBounds(0,0,96,96);first.draw(new Canvas(a));second.draw(new Canvas(b));
        int changed=0;for(int y=0;y<96;y++)for(int x=0;x<96;x++)if(a.getPixel(x,y)!=b.getPixel(x,y))changed++;a.recycle();b.recycle();check(changed>4,"Work icon has no visible badge difference");
    }
    @SuppressWarnings("unchecked")
    private boolean pickerHas(WidgetPickerActivity picker,UserHandle user){
        try{var field=WidgetPickerActivity.class.getDeclaredField("families");field.setAccessible(true);var families=(List<WidgetPicker.Family>)field.get(picker);return families.stream().anyMatch(f->f.styles().stream().anyMatch(s->s.info()!=null&&s.info().provider.getPackageName().equals(PACKAGE)&&s.info().getProfile().equals(user)));}
        catch(ReflectiveOperationException error){throw new AssertionError(error);}
    }
    void run(Bundle arguments){
        Bundle result=new Bundle();Instrumentation.ActivityMonitor uninstall=null;var context=test.getTargetContext();
        var recent=context.getSharedPreferences("app_recency",0);Map<String,?> original=recent.getAll();Set<String> changed=new HashSet<>();
        var preferences=context.getSharedPreferences("profile_instrumentation",0);
        try{
            foreground();main(()->catalog=AppCatalog.get(context));
            await(()->catalog.loaded()&&entry(false)!=null,"Personal fixture discovery");
            if("profiles_removed".equals(arguments.getString("suite"))){
                long serial=Long.parseLong(arguments.getString("removed_serial","-1"));check(serial>=0,"Missing removed serial");
                await(()->LauncherProfiles.user(context,serial)==null&&entry(true)==null,"Removed work profile remained accessible");
                main(()->{Workspace workspace=new Workspace(activity,new SenseWidgetHost(activity,20740),preferences);check(workspace.items.length()==2,"Saved shortcuts missing");View work=workspace.getChildAt(1);check(work!=null&&work.getAlpha()<1,"Removed shortcut is not visibly unavailable");work.performClick();});
                Thread.sleep(250);check(shell("dumpsys activity activities").lines().noneMatch(line->(line.contains("topResumedActivity")||line.contains("mResumedActivity"))&&line.contains(PACKAGE)),"Removed shortcut launched Personal copy");
                main(activity::showApps);await(()->find(activity.getWindow().getDecorView(),DrawerTabBar.class)!=null&&find(activity.getWindow().getDecorView(),DrawerTabBar.class).getWidth()>0,"Bottom controls layout");main(()->compactBar(false));
                result.putString("result","PASS: removed profile serial cannot resolve/relaunch Personal copy; unavailable desktop shortcut preserved");
            }else{
                await(()->entry(true)!=null,"Work fixture discovery");AppCatalog.Entry personal=entry(false),work=entry(true);changed.add(personal.key());changed.add(work.key());
                check(personal.component().equals(work.component())&&!personal.key().equals(work.key())&&personal.serial()!=work.serial(),"Personal/Work identities collapsed");
                main(()->badges(personal,work));
                main(()->{
                    recent.edit().remove(personal.key()).remove(work.key()).apply();AppRecency.record(context,personal);
                    check(AppRecency.ordered(context,List.of(work)).isEmpty(),"Personal launch leaked into Work recency");AppRecency.record(context,work);check(AppRecency.ordered(context,List.of(personal,work)).get(0).equals(work),"Profile recency ordering");
                    preferences.edit().clear().putString("items","[]").putInt("pages",1).putInt("currentPage",1).commit();Workspace workspace=new Workspace(activity,new SenseWidgetHost(activity,20740),preferences);workspace.addShortcut(personal);workspace.addShortcut(work);
                    check(workspace.items.length()==2&&workspace.items.optJSONObject(0).optLong("userSerial")==personal.serial()&&workspace.items.optJSONObject(1).optLong("userSerial")==work.serial(),"Desktop lost profile identity");
                    activity.showApps();check(activity.getWindow().getDecorView().findViewWithTag("drawer_profile")!=null,"Profile toggle missing");
                });
                showFixture(false);main(()->compactBar(true));main(()->{check(tag(activity.getWindow().getDecorView(),work.key())==null,"Work app leaked into Personal drawer");selectWork();});showFixture(true);
                main(()->check(tag(activity.getWindow().getDecorView(),personal.component())==null,"Personal app leaked into Work drawer"));
                main(()->{View toggle=activity.getWindow().getDecorView().findViewWithTag("drawer_profile");check(toggle.isSelected(),"Work toggle state missing");toggle.performClick();});showFixture(false);
                main(()->{View toggle=activity.getWindow().getDecorView().findViewWithTag("drawer_profile");check(!toggle.isSelected(),"Personal toggle state missing");toggle.performClick();});showFixture(true);
                main(()->{activity.getWindow().getDecorView().findViewWithTag("drawer_frequent").performClick();check(activity.getWindow().getDecorView().findViewWithTag("drawer_frequent").isSelected()&&activity.getWindow().getDecorView().findViewWithTag("drawer_profile").isSelected(),"Frequent changed profile");activity.getWindow().getDecorView().findViewWithTag("drawer_all").performClick();});showFixture(true);
                test.waitForIdleSync();Thread.sleep(350);try(var output=context.openFileOutput("drawer-profile-controls.png",0)){var shot=test.getUiAutomation().takeScreenshot();shot.compress(Bitmap.CompressFormat.PNG,100,output);shot.recycle();}

                final Intent[] deleted={null};uninstall=new Instrumentation.ActivityMonitor(){@Override public Instrumentation.ActivityResult onStartActivity(Intent intent){if(Intent.ACTION_DELETE.equals(intent.getAction())){deleted[0]=new Intent(intent);return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED,null);}return null;}};test.addMonitor(uninstall);
                main(()->{View icon=tag(activity.getWindow().getDecorView(),work.key());icon.performLongClick();View menu=activity.drawerAppMenu().contentForTests();check(menu!=null,"Work app popup missing");text(menu,"Uninstall").performClick();check(deleted[0]!=null&&work.user().equals(deleted[0].getParcelableExtra(Intent.EXTRA_USER,UserHandle.class)),"Uninstall target lost Work profile");});
                main(()->activity.launchApp(work.component(),work.serial()));
                boolean launched=false;for(int i=0;i<80&&!launched;i++){String tasks=shell("dumpsys activity activities");launched=tasks.lines().anyMatch(line->(line.contains("topResumedActivity")||line.contains("mResumedActivity"))&&line.contains("u"+Integer.parseInt(arguments.getString("work_id","-1"))+" ")&&line.contains(PACKAGE));if(!launched)Thread.sleep(70);}check(launched,"Work launch did not reach work-user Activity");
                foreground();await(()->activity.hasWindowFocus(),"Launcher foreground");
                main(()->{activity.showApps();selectWork();});showFixture(true);
                main(()->text("Pause work apps").performClick());await(()->LauncherProfiles.paused(context,work.user())&&text("Resume work apps")!=null&&text("Work apps are paused.")!=null,"Work pause state did not update");
                main(()->check(tag(activity.getWindow().getDecorView(),work.key())==null,"Paused Work icon still shown"));
                main(()->text("Resume work apps").performClick());await(()->!LauncherProfiles.paused(context,work.user())&&entry(true)!=null&&!entry(true).paused(),"Work resume did not update");showFixture(true);
                var providers=LauncherProfiles.widgets(context).stream().filter(p->p.provider.getPackageName().equals(PACKAGE)).toList();
                check(providers.stream().anyMatch(p->p.getProfile().equals(work.user()))&&providers.stream().anyMatch(p->p.getProfile().equals(personal.user())),"Widget discovery omitted a profile");
                var families=WidgetPicker.providerFamilies(context,WidgetPicker.families(context,providers));check(families.stream().filter(f->f.styles().stream().anyMatch(s->s.info()!=null&&s.info().provider.getPackageName().equals(PACKAGE))).count()==2,"Widget picker merged Personal/Work providers");
                WidgetPickerActivity picker=(WidgetPickerActivity)test.startActivitySync(new Intent(context,WidgetPickerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                try{
                    await(()->pickerHas(picker,work.user())&&pickerHas(picker,personal.user()),"Picker UI omitted a profile");
                    main(()->LauncherProfiles.setPaused(picker,work.user(),true));await(()->LauncherProfiles.paused(context,work.user())&&!pickerHas(picker,work.user())&&pickerHas(picker,personal.user()),"Picker retained paused Work providers");
                    main(()->LauncherProfiles.setPaused(picker,work.user(),false));await(()->!LauncherProfiles.paused(context,work.user())&&pickerHas(picker,work.user()),"Picker did not restore Work providers");
                }finally{main(picker::finish);}
                var manager=android.appwidget.AppWidgetManager.getInstance(context);var host=new android.appwidget.AppWidgetHost(context,20741);int widget=host.allocateAppWidgetId();
                try{
                    var provider=LauncherProfiles.widgets(context).stream().filter(info->info.provider.getPackageName().equals(PACKAGE)&&info.getProfile().equals(work.user())).findFirst().orElseThrow();
                    test.getUiAutomation().adoptShellPermissionIdentity("android.permission.BIND_APPWIDGET");
                    try{check(manager.bindAppWidgetIdIfAllowed(widget,work.user(),provider.provider,null),"Work widget bind failed");}finally{test.getUiAutomation().dropShellPermissionIdentity();}
                    check(manager.getAppWidgetInfo(widget).getProfile().equals(work.user()),"Bound widget targeted Personal profile");
                }finally{host.deleteAppWidgetId(widget);host.deleteHost();}
                result.putString("result","PASS: duplicate app identities, real work badge, profile-separated drawer and recency, persisted desktop targets, profile-targeted uninstall, actual Work activity launch, pause/resume, live picker profile changes and Work-widget binding");result.putLong("work_serial",work.serial());
            }
        }catch(Throwable e){result.putString("error",android.util.Log.getStackTraceString(e));}
        finally{
            if(uninstall!=null)test.removeMonitor(uninstall);var editor=recent.edit();for(String key:changed){Object old=original.get(key);if(old instanceof Long value)editor.putLong(key,value);else editor.remove(key);}editor.apply();
            if("profiles_removed".equals(arguments.getString("suite")))preferences.edit().clear().apply();
        }
        test.finish(result.containsKey("error")?Activity.RESULT_CANCELED:Activity.RESULT_OK,result);
    }
}
