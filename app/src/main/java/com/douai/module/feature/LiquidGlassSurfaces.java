package com.douai.module.feature;

import android.view.View;
import android.view.ViewGroup;

import com.douai.module.scan.HostAdaptation;

/** Selects backgrounds with a verified host layout contract. */
final class LiquidGlassSurfaces {
    private LiquidGlassSurfaces() { }

    static boolean matches(View view) {
        HostAdaptation.Profile profile=HostAdaptation.currentProfile();
        if(profile==HostAdaptation.PROFILE_413)
            return LiquidGlassCommentSurfaces.matches(view,true)
                    || LiquidGlassProfileSurfaces.matches(view)
                    || LiquidGlassSidebarSurfaces.matches(view);
        return profile==HostAdaptation.PROFILE_410 && LiquidGlassCommentSurfaces.matches(view,false);
    }

    static boolean typed(View view,String name) {
        return view!=null && LiquidGlassTargets.hasClass(view,name);
    }

    static View parent(View view) {
        return view!=null && view.getParent() instanceof View parent?parent:null;
    }

    static View child(View view,int id) {
        if(view instanceof ViewGroup group){
            for(int i=0;i<group.getChildCount();i++){
                View child=group.getChildAt(i);
                if(child.getId()==id)return child;
            }
        }
        return null;
    }
}
