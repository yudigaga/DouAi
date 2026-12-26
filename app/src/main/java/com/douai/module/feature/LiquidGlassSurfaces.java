package com.douai.module.feature;

import android.view.View;
import android.view.ViewGroup;

import com.douai.module.scan.HostAdaptation;

/** Selects backgrounds with a verified host layout contract. */
final class LiquidGlassSurfaces {
    private LiquidGlassSurfaces() { }

    static boolean matches(View view) {
        HostAdaptation.Profile profile=HostAdaptation.currentProfile();
        if(HostAdaptation.is413Or417(profile))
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

    /** The comment, profile and sidebar contracts use the original 41.3 surface IDs. */
    static int surfaceId(View view) {
        int id = view.getId();
        if (HostAdaptation.currentProfile() != HostAdaptation.PROFILE_417) return id;
        return switch (id) {
            case 0x7f0a1653 -> 0x7f0a1646;
            case 0x7f0a1a27 -> 0x7f0a1a35;
            case 0x7f0a2448 -> 0x7f0a2443;
            case 0x7f0a245e -> 0x7f0a2459;
            case 0x7f0a24be -> 0x7f0a24ba;
            case 0x7f0a2b30 -> 0x7f0a2b3a;
            case 0x7f0a3c84 -> 0x7f0a3cb4;
            case 0x7f0a3c86 -> 0x7f0a3cb6;
            case 0x7f0a3c87 -> 0x7f0a3cb7;
            case 0x7f0a41d5 -> 0x7f0a4211;
            case 0x7f0a41d6 -> 0x7f0a4212;
            case 0x7f0a5617 -> 0x7f0a567f;
            case 0x7f0a6fc8 -> 0x7f0a7032;
            case 0x7f0a7087 -> 0x7f0a70f7;
            case 0x7f0a745c -> 0x7f0a74bc;
            case 0x7f0a7b12 -> 0x7f0a7b5d;
            case 0x7f0a7b16 -> 0x7f0a7b60;
            case 0x7f0a7b57 -> 0x7f0a7ba5;
            case 0x7f0a7b5b -> 0x7f0a7ba9;
            case 0x7f0a856e -> 0x7f0a85d1;
            case 0x7f0a85ab -> 0x7f0a860d;
            case 0x7f0a8624 -> 0x7f0a8687;
            case 0x7f0a8625 -> 0x7f0a8688;
            case 0x7f0a8632 -> 0x7f0a8695;
            case 0x7f0a9328 -> 0x7f0a938b;
            case 0x7f0a9329 -> 0x7f0a938c;
            case 0x7f0a932b -> 0x7f0a938e;
            case 0x7f0a932c -> 0x7f0a938f;
            case 0x7f0a93c6 -> 0x7f0a942c;
            case 0x7f0a9d29 -> 0x7f0a9d99;
            case 0x7f0aa0a4 -> 0x7f0aa102;
            case 0x7f0ab81d -> 0x7f0ab8d7;
            case 0x7f0ab897 -> 0x7f0ab955;
            case 0x7f0acdb0 -> 0x7f0ace79;
            case 0x7f0a16b5, 0x7f0a1cfb, 0x7f0a1dfc, 0x7f0a226b, 0x7f0a28dd,
                    0x7f0a74f1, 0x7f0a795e, 0x7f0a7bdb, 0x7f0a8f6c, 0x7f0a9455 -> id;
            default -> View.NO_ID;
        };
    }

    static View child(View view,int id) {
        if(view instanceof ViewGroup group){
            for(int i=0;i<group.getChildCount();i++){
                View child=group.getChildAt(i);
                if(surfaceId(child)==id)return child;
            }
        }
        return null;
    }
}
