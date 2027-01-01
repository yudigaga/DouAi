package com.douai.module.feature;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.ImageView;
import com.douai.module.scan.HostAdaptation;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Observes window and touch lifecycle without consuming or rewriting host events. */
public final class LiquidGlassWindowHooks implements AutoCloseable {
    private final BehaviorHookGroup hooks,routingHooks,collectionHooks;
    private boolean routingEnabled;
    public LiquidGlassWindowHooks(XposedInterface framework,LiquidGlassController controller,Consumer<String> logger) {
        this(framework,controller,null,logger);
    }
    @android.annotation.SuppressLint("PrivateApi") // Optional LSPosed observation of PopupDecorView; reflection failure retains Activity/Dialog observers.
    public LiquidGlassWindowHooks(XposedInterface framework,LiquidGlassController controller,ClassLoader hostClassLoader,
            Consumer<String> logger) {
        Consumer<String> log=logger==null?ignored->{}:logger;
        hooks=new BehaviorHookGroup("liquid_glass",log);
        routingHooks=new BehaviorHookGroup("liquid_glass_touch",log);
        collectionHooks=new BehaviorHookGroup("liquid_glass_collect",log);
        try {
            hooks.add(framework,Dialog.class.getDeclaredMethod("show"),chain->{
                Object result=chain.proceed();
                try {Dialog dialog=(Dialog)chain.getThisObject();
                    if(dialog.isShowing() && dialog.getWindow()!=null)controller.onWindow(dialog.getWindow().getDecorView());
                }catch(RuntimeException|LinkageError failure){log.accept("liquid_glass: dialog_attach_failed");}
                return result;
            });
            hooks.add(framework,Dialog.class.getDeclaredMethod("dismiss"),chain->{
                Dialog dialog=(Dialog)chain.getThisObject();View root=dialog.getWindow()==null?null:dialog.getWindow().getDecorView();
                Object result=chain.proceed();controller.onWindowClosed(root);return result;
            });
            observeTouch(framework,controller,Activity.class,log);
            observeTouch(framework,controller,Dialog.class,log);
            for(Method method:PopupWindow.class.getDeclaredMethods()) {
                if(!method.getName().equals("showAtLocation") && !method.getName().equals("showAsDropDown"))continue;
                hooks.add(framework,method,chain->{
                    Object result=chain.proceed();
                    try {PopupWindow popup=(PopupWindow)chain.getThisObject();
                        if(popup.isShowing() && popup.getContentView()!=null)controller.onWindow(popup.getContentView().getRootView());
                    }catch(RuntimeException|LinkageError failure){log.accept("liquid_glass: popup_attach_failed");}
                    return result;
                });
            }
            hooks.add(framework,PopupWindow.class.getDeclaredMethod("dismiss"),chain->{
                PopupWindow popup=(PopupWindow)chain.getThisObject();
                View root=popup.getContentView()==null?null:popup.getContentView().getRootView();
                Object result=chain.proceed();controller.onWindowClosed(root);return result;
            });
            try {observeTouch(framework,controller,Class.forName("android.widget.PopupWindow$PopupDecorView"),log);}
            catch(ClassNotFoundException ignored){log.accept("liquid_glass: popup_touch_observer_unavailable");}
        }catch(ReflectiveOperationException|RuntimeException|LinkageError failure){routingHooks.close();hooks.close();throw new IllegalStateException("Glass window hooks unavailable",failure);}
        installTopTitleSize(framework,controller,hostClassLoader,log);
        installRouting(framework,controller,hostClassLoader,log);
        installCollectionState(framework, controller, hostClassLoader, log);
        if (hostClassLoader != null && HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417) {
            try {
                Class<?> page = Class.forName("com.ss.android.ugc.aweme.search.entrance.siyuzhanghao.comment.component.CommentPageSearchModule",
                        false, hostClassLoader);
                Method bind = HostReflectionCache.REFLECTION.declaredMethod(page, "LJJIIZ", "(Landroid/view/View;)V");
                if (Modifier.isStatic(bind.getModifiers())) throw new NoSuchMethodException("Comment loupe binding changed");
                hooks.add(framework, bind, commentLoupe(controller, page, log));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                reportRouting(log, "liquid_glass: comment_loupe_unavailable=" + failure.getClass().getSimpleName());
            }
            try {
                Class<?> corner = Class.forName(HomeUiCustomization.TOP_CORNER, false, hostClassLoader);
                Method visibility = corner.getDeclaredMethod("setVisibility", int.class);
                if (!FrameLayout.class.isAssignableFrom(corner) || Modifier.isStatic(visibility.getModifiers())
                        || visibility.getReturnType() != void.class)
                    throw new NoSuchMethodException("Top corner visibility changed");
                hooks.add(framework, visibility, chain -> {
                    Object result = chain.proceed();
                    controller.nativeCornerVisibility((View) chain.getThisObject());
                    return result;
                });
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                reportRouting(log, "liquid_glass: corner_visibility_unavailable=" + failure.getClass().getSimpleName());
            }
            try {
                Class<?> expansion = Class.forName("X.0dty", false, hostClassLoader);
                Method gate = HostReflectionCache.REFLECTION.declaredMethod(expansion, "LIZ", "()Z");
                if (!Modifier.isStatic(gate.getModifiers()))
                    throw new NoSuchMethodException("Right action expansion contract changed");
                hooks.add(framework, gate, rightActionExpansion(controller, log));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                reportRouting(log, "liquid_glass: right_action_expansion_unavailable=" + failure.getClass().getSimpleName());
            }
        }
    }
    static XposedInterface.Hooker commentLoupe(LiquidGlassController controller, Class<?> page,
                                                 Consumer<String> log) throws ReflectiveOperationException {
        Field owner = page.getDeclaredField("e"), icon = page.getDeclaredField("f"), scene = page.getDeclaredField("g");
        if (owner.getType() != FrameLayout.class || icon.getType() != ImageView.class || scene.getType() != String.class
                || Modifier.isStatic(owner.getModifiers() | icon.getModifiers() | scene.getModifiers()))
            throw new NoSuchFieldException("Comment loupe contract changed");
        AtomicBoolean unavailable = new AtomicBoolean();
        return chain -> {
            // Let the host bind the icon and its touch delegate even when the theme may change mid-page.
            Object result = chain.proceed();
            Object module = chain.getThisObject();
            try {
                ImageView image = (ImageView) icon.get(module);
                String source = (String) scene.get(module);
                if (LiquidGlassCommentSurfaces.isPageLoupe(owner.get(module), image))
                    controller.nativeCommentLoupe(image, source);
                else if ("feed".equals(source) && unavailable.compareAndSet(false, true))
                    reportRouting(log, "liquid_glass: comment_loupe=unmatched_feed");
            } catch (IllegalAccessException | RuntimeException | LinkageError failure) {
                if (unavailable.compareAndSet(false, true))
                    reportRouting(log, "liquid_glass: comment_loupe_read_failed=" + failure.getClass().getSimpleName());
            }
            return result;
        };
    }
    static XposedInterface.Hooker rightActionExpansion(LiquidGlassController controller, Consumer<String> log) {
        AtomicBoolean reported = new AtomicBoolean();
        return chain -> {
            boolean expanded = (boolean) chain.proceed();
            if (!expanded || !controller.glassEnabled()) return expanded;
            // The native false branch clears the extra parent listeners and retains the icon and count bindings.
            if (reported.compareAndSet(false, true))
                reportRouting(log, "liquid_glass: right_action_expansion=disabled");
            return false;
        };
    }
    private void installCollectionState(XposedInterface framework, LiquidGlassController controller,
                                        ClassLoader loader, Consumer<String> log) {
        if (loader == null || HostAdaptation.currentProfile() != HostAdaptation.PROFILE_417) return;
        try {
            Class<?> binding = Class.forName("X.0dvK", false, loader);
            Class<?> animation = Class.forName("X.1gLS", false, loader);
            HostReflectionCache.Resolver reflection = HostReflectionCache.REFLECTION;
            Field state = reflection.field(animation, "LJI");
            Method artwork = reflection.declaredMethod(binding, "LJII", "()Lcom/airbnb/lottie/LottieAnimationView;");
            Method owner = reflection.declaredMethod(binding, "rootView", "()Landroid/view/View;");
            if (binding.getSuperclass() != animation || state.getType() != Boolean.class
                    || Modifier.isStatic(state.getModifiers()) || state.getDeclaringClass() != animation)
                throw new NoSuchMethodException("Single-layer collect contract changed");
            XposedInterface.Hooker observe = chain -> {
                Object result = chain.proceed();
                Object source = chain.getThisObject();
                if (binding.isInstance(source)) try {
                    Object image = artwork.invoke(source);
                    if (image instanceof ImageView icon && owner.invoke(source) instanceof View action)
                        controller.nativeCollectState(action, icon, (Boolean) state.get(source));
                } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                    reportRouting(log, "liquid_glass: native_collect_state_unavailable=" + failure.getClass().getSimpleName());
                }
                return result;
            };
            collectionHooks.add(framework, reflection.declaredMethod(binding, "onBind", "()V"), observe);
            collectionHooks.add(framework, reflection.declaredMethod(animation, "LIZIZ", "(Z)V"), observe);
            collectionHooks.add(framework, reflection.declaredMethod(animation, "LIZJ", "(Z)V"), observe);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            collectionHooks.close();
            reportRouting(log, "liquid_glass: native_collect_hook_unavailable=" + failure.getClass().getSimpleName());
        }
    }
    private void installTopTitleSize(XposedInterface framework,LiquidGlassController controller,ClassLoader loader,Consumer<String> log) {
        if(loader==null || !HostAdaptation.is413Or417())return;
        boolean is417=HostAdaptation.currentProfile()==HostAdaptation.PROFILE_417;
        try {
            Class<?> delegate=Class.forName(is417?"X.0gnp":"X.0lmV",false,loader);
            Field title=HostReflectionCache.REFLECTION.field(delegate,"j");
            if(title.getDeclaringClass()!=delegate || Modifier.isStatic(title.getModifiers())
                    || !"com.bytedance.dux.text.DuxTextView".equals(title.getType().getName())
                    || !TextView.class.isAssignableFrom(title.getType()))throw new NoSuchFieldException("Native top title changed");
            Method sizeWriter=HostReflectionCache.REFLECTION.declaredMethod(delegate,"LJJIIZ","(I)V");
            if(sizeWriter==null || Modifier.isStatic(sizeWriter.getModifiers()))throw new NoSuchMethodException("Native top size writer changed");
            hooks.add(framework,sizeWriter,chain->{
                int requested=(Integer)chain.getArg(0),applied=requested;
                try {
                    Object view=title.get(chain.getThisObject());
                    if(view instanceof TextView)applied=controller.nativeTopTitleSize((TextView)view,requested);
                }catch(IllegalAccessException|RuntimeException|LinkageError ignored){/* Keep the host's request. */}
                return applied==requested?chain.proceed():chain.proceed(new Object[]{applied});
            });
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable) {
            reportRouting(log,"liquid_glass: native_top_title_size_unavailable="+unavailable.getClass().getSimpleName());
            return;
        }
        try {
            Class<?> measurer=Class.forName(is417?"X.0gki":"X.0lis",false,loader);
            Method remeasure=HostReflectionCache.REFLECTION.declaredMethod(measurer,"LJII",
                    is417?"(LX/0gka;Z)V":"(LX/0lil;Z)V");
            // ART can inline the tiny setter into the verified host remeasure loop.
            if(remeasure==null || Modifier.isStatic(remeasure.getModifiers()) || !framework.deoptimize(remeasure))
                reportRouting(log,"liquid_glass: native_top_title_remeasure_deopt_unconfirmed");
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable) {
            reportRouting(log,"liquid_glass: native_top_title_remeasure_deopt_unconfirmed="+unavailable.getClass().getSimpleName());
        }
    }
    private void installRouting(XposedInterface framework,LiquidGlassController controller,ClassLoader loader,Consumer<String> log) {
        if(loader==null)return;
        try {
            Class<?> delegate=Class.forName("com.ss.android.ugc.aweme.o.seekbar.views.touch.ProTouchDelegateFrameLayout",false,loader);
            Method dispatch=delegate.getDeclaredMethod("dispatchTouchEvent",MotionEvent.class);
            if(dispatch.getReturnType()!=boolean.class || Modifier.isStatic(dispatch.getModifiers()))
                throw new NoSuchMethodException("Native delegate dispatch contract changed");
            routingHooks.add(framework,dispatch,touchObserver(controller,log,true));
            Class<?> component=Class.forName(HomeUiHostContract.progressDelegateComponent(),false,loader);
            // Resolve the exact DEX signature without asking lint to parse this obfuscated class as a Java type.
            Method bounds=HostReflectionCache.REFLECTION.declaredMethod(component,"getDelegateBound","()Landroid/graphics/Rect;");
            if(bounds.getReturnType()!=Rect.class || Modifier.isStatic(bounds.getModifiers()))
                throw new NoSuchMethodException("Native delegate Rect contract changed");
            routingHooks.add(framework,bounds,chain->{
                Object original=chain.proceed();
                if(!(original instanceof Rect))return original;
                try {return WindowProgressTouchBridge.filterDelegateBounds(chain.getThisObject(),(Rect)original);}
                catch(RuntimeException|LinkageError failure) {
                    disableRouting();reportRouting(log,"liquid_glass: native_touch_routing_runtime_unavailable");return original;
                }
            });
            WindowProgressTouchBridge.enableRouting();routingEnabled=true;
            reportRouting(log,"liquid_glass: native_touch_routing_registered");
        }catch(ReflectiveOperationException|RuntimeException|LinkageError failure) {
            disableRouting();routingHooks.close();reportRouting(log,"liquid_glass: native_touch_routing_unavailable="+failure.getClass().getSimpleName());
        }
    }
    private static void reportRouting(Consumer<String> log,String message) {
        try {log.accept(message);}catch(RuntimeException|LinkageError ignored){/* Optional routing diagnostics cannot disable window observation. */}
    }
    private void disableRouting() {
        if(routingEnabled){routingEnabled=false;WindowProgressTouchBridge.disableRouting();}
    }
    private void observeTouch(XposedInterface framework,LiquidGlassController controller,Class<?> type,Consumer<String> log) {
        try {
            hooks.add(framework,type.getDeclaredMethod("dispatchTouchEvent",MotionEvent.class),touchObserver(controller,log,false));
        }catch(NoSuchMethodException|RuntimeException failure){log.accept("liquid_glass: touch_observer_unavailable="+type.getName());}
    }
    private XposedInterface.Hooker touchObserver(LiquidGlassController controller,Consumer<String> log,boolean critical) {
        return chain->{
            MotionEvent event=(MotionEvent)chain.getArg(0);
            View dispatchRoot=null;
            try {dispatchRoot=dispatchRoot(chain.getThisObject());controller.onTouch(event,dispatchRoot);}
            catch(RuntimeException|LinkageError failure) {
                if(critical)disableRouting();
                reportRouting(log,critical?"liquid_glass: native_touch_routing_before_failed":"liquid_glass: touch_observer_failed");
            }
            try {return chain.proceed();}
            finally {
                try {controller.onTouchDispatched(event,dispatchRoot);}
                catch(RuntimeException|LinkageError failure) {
                    if(critical)disableRouting();
                    reportRouting(log,critical?"liquid_glass: native_touch_routing_after_failed":"liquid_glass: touch_completion_observer_failed");
                }
            }
        };
    }
    private static View dispatchRoot(Object source) {
        if(source instanceof Activity) {
            android.view.Window window=((Activity)source).getWindow();return window==null?null:window.getDecorView();
        }
        if(source instanceof Dialog) {
            android.view.Window window=((Dialog)source).getWindow();return window==null?null:window.getDecorView();
        }
        return source instanceof View?((View)source).getRootView():null;
    }
    @Override public void close(){disableRouting();collectionHooks.close();routingHooks.close();hooks.close();}
}
