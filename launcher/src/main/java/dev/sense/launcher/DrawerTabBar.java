package dev.sense.launcher;

import android.content.Context;
import android.view.*;
import android.widget.Button;
import android.widget.LinearLayout;
import android.graphics.drawable.*;
import dev.sense.framework.*;

/** Compact drawer controls: view selectors at left, current-profile toggle at right. */
final class DrawerTabBar extends LinearLayout {
    DrawerTabBar(Context context,boolean frequent,boolean hasWork,boolean work,Runnable showFrequent,Runnable showAll,Runnable switchProfile){
        super(context);setOrientation(HORIZONTAL);setBackground(context.getDrawable(R.drawable.sense_drawer_slide_bar));setPadding(dp(4),0,dp(4),0);setGravity(Gravity.BOTTOM);setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        compact(addIconTab("Frequent",dev.sense.framework.R.drawable.sense_common_icon_starred_rest,dev.sense.framework.R.drawable.sense_common_icon_starred_on,frequent,showFrequent),"drawer_frequent","Frequent",frequent);
        compact(addIconTab("All apps",dev.sense.framework.R.drawable.sense_common_icon_my_apps_rest,dev.sense.framework.R.drawable.sense_common_icon_my_apps_on,!frequent,showAll),"drawer_all","All apps",!frequent);
        addView(new View(context),new LayoutParams(0,1,1));
        if(hasWork){
            var toggle=addTab("",work,switchProfile);String current=work?"Work":"Personal",target=work?"Personal":"Work";
            var icon=context.getDrawable(work?dev.sense.launcher.R.drawable.drawer_profile_work:dev.sense.launcher.R.drawable.drawer_profile_personal);
            icon.setBounds(0,0,dp(28),dp(28));toggle.setCompoundDrawablesRelative(icon,null,null,null);
            compact(toggle,"drawer_profile",current+" apps; switch to "+target,work);toggle.setStateDescription(current);
            toggle.setAccessibilityDelegate(new View.AccessibilityDelegate(){@Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo info){super.onInitializeAccessibilityNodeInfo(host,info);info.setClassName("android.widget.Switch");info.setCheckable(true);info.setChecked(work);}});
        }
    }
    private void compact(Button button,String tag,String description,boolean selected){
        Drawable icon=button.getCompoundDrawablesRelative()[0];
        button.setCompoundDrawablesRelative(null,null,null,null);
        if(icon!=null){
            LayerDrawable centered=new LayerDrawable(new Drawable[]{icon});
            centered.setLayerSize(0,dp(28),dp(28));centered.setLayerGravity(0,Gravity.CENTER);
            button.setForeground(centered);button.setForegroundGravity(Gravity.FILL);
        }
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},getContext().getDrawable(dev.sense.framework.R.drawable.sense_common_subnav_selector_tab));
        states.addState(new int[]{android.R.attr.state_selected},getContext().getDrawable(dev.sense.framework.R.drawable.sense_common_subnav_selector_tab));
        states.addState(new int[]{},new ColorDrawable(0x00000000));
        button.setBackground(states);
        button.setText("");button.setTag(tag);button.setPadding(0,0,0,0);button.setCompoundDrawablePadding(0);button.setGravity(Gravity.CENTER);
        button.setContentDescription(description+(tag.equals("drawer_profile")?"":selected?", selected":""));button.setTooltipText(description);
        LayoutParams size=new LayoutParams(dp(56),dp(48));size.setMargins(dp(2),0,dp(2),0);button.setLayoutParams(size);
    }
    private Button addTab(String title,boolean selected,Runnable action){
        Button button=new Button(getContext());button.setText(title);button.setSelected(selected);
        button.setMinWidth(0);button.setMinimumWidth(0);button.setMinHeight(0);button.setMinimumHeight(0);button.setStateListAnimator(null);
        button.setOnClickListener(v->action.run());addView(button);return button;
    }
    private Button addIconTab(String title,int rest,int active,boolean selected,Runnable action){
        Button button=addTab(title,selected,action);StateListDrawable icon=new StateListDrawable();
        icon.addState(new int[]{android.R.attr.state_selected},getContext().getDrawable(active));
        icon.addState(new int[]{android.R.attr.state_pressed},getContext().getDrawable(active));
        icon.addState(new int[]{},getContext().getDrawable(rest));icon.setBounds(0,0,dp(28),dp(28));
        button.setCompoundDrawablesRelative(icon,null,null,null);return button;
    }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
}
