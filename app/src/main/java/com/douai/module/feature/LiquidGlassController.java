package com.douai.module.feature;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import com.douai.module.config.LiquidGlassSettings;
import com.douai.module.config.HomeUiCustomizationSettings;
import com.douai.module.config.LocalOptions;
import com.douai.module.scan.HostAdaptation;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/** Window-scoped native surfaces; does not claim to restyle opaque renderer internals. */
public final class LiquidGlassController implements Application.ActivityLifecycleCallbacks, AutoCloseable {
    private static final int MAX_CACHED_NAVIGATION_NODES=256;
    private static final long REVEAL_TIMEOUT_MS=80;
    private final Application app;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Consumer<String> log;
    private final Map<View,Monitor> windows=new IdentityHashMap<>();
    private final Map<View,WeakReference<Activity>> known=new WeakHashMap<>();
    private final Map<ImageView,Boolean> feedLoupes=new WeakHashMap<>();
    private final Set<Activity> resumed=Collections.newSetFromMap(new IdentityHashMap<>());
    private volatile LiquidGlassSettings settings;
    private LocalOptions options;
    private volatile boolean closed;
    private boolean reportedPageLoupe,reportedFeedLoupe;
    private boolean interacting;
    private long sampleUntil;
    private java.util.function.Supplier<AutoPlayHook> playback;
    private final java.util.function.Function<View,Object> pausedFrame = this::pausedFrameFor;
    private final Runnable releaseTouch=()->motionInteracting(false);

    public static boolean supports(HostAdaptation.Profile profile) {
        return profile == HostAdaptation.PROFILE_410 || HostAdaptation.is413Or417(profile);
    }

    public LiquidGlassController(Context context,LocalOptions options,Consumer<String> log) {
        app=(Application)context.getApplicationContext();this.log=log==null?ignored->{}:log;
        this.options=options;settings=LiquidGlassSettings.read(options);
        app.registerActivityLifecycleCallbacks(this);
    }

    public void setPlaybackProvider(java.util.function.Supplier<AutoPlayHook> provider) {
        playback = provider;
    }

    private Object pausedFrameFor(View source) {
        if (interacting || android.os.SystemClock.uptimeMillis() < sampleUntil) return null;
        AutoPlayHook player = playback == null ? null : playback.get();
        return player == null ? null : player.pausedFrameFor(source);
    }

    public void setOptions(LocalOptions options) {
        if(closed)return;
        LiquidGlassSettings next=LiquidGlassSettings.read(options);
        if(next.enabled && Looper.myLooper()!=Looper.getMainLooper()) {
            try {
                // Publication already runs on the host worker; new windows reuse this checked metadata.
                HomeUiCustomizationSettings.readEncodedIcons(options.text(HomeUiCustomizationSettings.ICONS,"{}"));
            } catch(RuntimeException|LinkageError invalidIcons) {
                // The UI consumer retains its last valid icons and reports the invalid snapshot as before.
            }
        }
        run(()->{
            if(closed)return;this.options=options;settings=next;
            ArrayList<Monitor> existing=new ArrayList<>(windows.values());
            if(!settings.enabled)clearWindows();
            else for(Map.Entry<View,WeakReference<Activity>> entry:new ArrayList<>(known.entrySet())) {
                Activity owner=entry.getValue().get();
                if(owner!=null && resumed.contains(owner) && windowPresent(entry.getKey()))attach(entry.getKey(),owner);
            }
            // New monitors already consumed this snapshot in attach(); refresh only existing windows.
            for(Monitor monitor:existing)if(windows.get(monitor.root)==monitor) {
                monitor.rejectedLayouts.clear();
                monitor.clearanceRejected.clear();
                monitor.customization.setOptionsDeferred(options);monitor.refresh();
            }
            updateMotion();
        });
    }

    public void onWindow(View root) {
        if(root==null)return;
        run(()->{
            if(closed)return;Activity owner=activity(root.getContext());
            if(owner==null && resumed.size()==1)owner=resumed.iterator().next();
            if(owner==null || owner.isFinishing() || owner.isDestroyed())return;
            known.put(root,new WeakReference<>(owner));
            if(settings.enabled && resumed.contains(owner))attach(root,owner);
        });
    }

    public void onWindowClosed(View root) {
        if(root==null)return;
        run(()->{Monitor monitor=windows.get(root);if(monitor!=null)monitor.close();known.remove(root);updateMotion();});
    }

    int nativeTopTitleSize(android.widget.TextView title,int requestedPx) {
        if(closed || Looper.myLooper()!=main.getLooper())return requestedPx;
        Monitor monitor=windows.get(title.getRootView());
        return monitor==null?requestedPx:monitor.customization.nativeTopTitleSize(title,requestedPx);
    }

    boolean glassEnabled() {
        return !closed && settings.enabled;
    }

    void nativeCommentLoupe(ImageView icon,String scene) {
        if(closed || Looper.myLooper()!=main.getLooper())return;
        if(scene==null)feedLoupes.remove(icon);
        else feedLoupes.put(icon,"feed".equals(scene));
    }

    void nativeCornerVisibility(View owner) {
        if(!glassEnabled() || Looper.myLooper()!=main.getLooper())return;
        Monitor monitor=windows.get(owner.getRootView());
        if(monitor!=null)monitor.customization.nativeCornerVisibility(owner);
    }

    void nativeCollectState(View owner, ImageView image, Boolean value) {
        if (closed || Looper.myLooper() != main.getLooper()) return;
        Monitor monitor = windows.get(image.getRootView());
        if (monitor != null) monitor.customization.nativeCollectState(owner, image, value);
    }
    public void onTouch(MotionEvent event) {
        onTouch(event,null);
    }
    void onTouch(MotionEvent event,View dispatchRoot) {
        if(event==null || closed)return;
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){main.removeCallbacks(releaseTouch);motionInteracting(true);
            Monitor monitor=windows.get(dispatchRoot);if(monitor!=null)monitor.clearance.onTouch(event);}
        else if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL)main.post(releaseTouch);
    }
    /** Called after native window dispatch so a protected DOWN remains protected for its entire gesture. */
    public void onTouchDispatched(MotionEvent event) {
        onTouchDispatched(event,null);
    }
    void onTouchDispatched(MotionEvent event,View dispatchRoot) {
        if(closed || event==null)return;
        Monitor monitor=windows.get(dispatchRoot);if(monitor!=null)monitor.clearance.onTouchDispatched(event);
    }
    private void motionInteracting(boolean value){
        if(closed)return;
        interacting=value;
        for(Monitor monitor:windows.values()) {
            if(value){
                monitor.backdrop.invalidatePausedSample();
                monitor.wakeCapture();
            }
            monitor.motion.setInteracting(value);
        }
        // A seek can deliver its final video buffer after the finger has lifted.
        if(!value)sampleUntil=android.os.SystemClock.uptimeMillis()+350;
    }

    private void attach(View root,Activity owner) {
        if(windows.containsKey(root))return;
        Monitor monitor=new Monitor(root,owner);windows.put(root,monitor);monitor.attach();
    }
    private void updateMotion() {
        for(Monitor monitor:windows.values()) {
            ArrayList<View> targets=new ArrayList<>();
            Set<View> blocked=monitor.clearance.blockedViews();
            if(monitor.root.isShown() && foregroundWindow(monitor)) {
                for(View candidate:monitor.motionCandidates) {
                    Binding binding=monitor.bindings.get(candidate);
                    if(!blocked.contains(candidate) && (binding==null || !binding.clearanceFallback))targets.add(candidate);
                }
            }
            monitor.motion.setTargets(targets,monitor.root,monitor.lightCallback);
            boolean requested=settings.enabled && settings.gravity && !targets.isEmpty();
            monitor.motion.setActive(requested);
            monitor.motion.setInteracting(interacting);
            String state="requested="+requested+";targets="+targets.size()+";blocked="+blocked.size();
            if(!state.equals(monitor.lastMotionState)) {
                monitor.lastMotionState=state;log.accept("liquid_glass: motion_"+state);
            }
        }
    }
    private boolean foregroundWindow(Monitor monitor) {
        if(!resumed.contains(monitor.owner))return false;
        for(Monitor peer:windows.values())if(peer.owner==monitor.owner && peer.root.hasWindowFocus())return true;
        return false;
    }
    private static boolean windowPresent(View root){return root.isAttachedToWindow() || root.getParent()!=null;}
    private void clearWindows() {
        for(Monitor monitor:new ArrayList<>(windows.values()))monitor.close();windows.clear();
    }
    @Override public void onActivityResumed(Activity activity) {
        run(()->{
            if(closed)return;resumed.add(activity);onWindow(activity.getWindow().getDecorView());
            if(settings.enabled)for(Map.Entry<View,WeakReference<Activity>> entry:new ArrayList<>(known.entrySet())) {
                if(entry.getValue().get()==activity && windowPresent(entry.getKey()))attach(entry.getKey(),activity);
            }
        });
    }
    @Override public void onActivityPaused(Activity activity) {
        run(()->{
            resumed.remove(activity);main.removeCallbacks(releaseTouch);motionInteracting(false);
            for(Monitor monitor:new ArrayList<>(windows.values()))if(monitor.owner==activity)monitor.close();
            updateMotion();
        });
    }
    @Override public void onActivityDestroyed(Activity activity) {
        onActivityPaused(activity);run(()->known.entrySet().removeIf(e->e.getValue().get()==activity));
    }
    @Override public void close() {
        run(()->{if(closed)return;closed=true;main.removeCallbacks(releaseTouch);clearWindows();
            known.clear();feedLoupes.clear();resumed.clear();app.unregisterActivityLifecycleCallbacks(this);});
    }
    private void run(Runnable runnable){if(Looper.myLooper()==main.getLooper())runnable.run();else main.post(runnable);}
    private static Activity activity(Context context) {
        for(int i=0;i<20 && context!=null;i++) {
            if(context instanceof Activity)return(Activity)context;
            if(!(context instanceof ContextWrapper))break;
            Context next=((ContextWrapper)context).getBaseContext();if(next==context)break;context=next;
        }return null;
    }

    private final class Monitor implements ViewTreeObserver.OnGlobalLayoutListener,
            ViewTreeObserver.OnScrollChangedListener,ViewTreeObserver.OnWindowFocusChangeListener,
            ViewTreeObserver.OnPreDrawListener,View.OnAttachStateChangeListener,AutoCloseable {
        final View root;final Activity owner;final LiquidGlassBackdrop backdrop;final LiquidGlassMotion motion;
        final HomeUiCustomization customization;
        final NavigationGlassClearance clearance;
        final Map<View,Binding> bindings=new LinkedHashMap<>();
        final ArrayList<Binding> commentContainers=new ArrayList<>();
        final ArrayList<View> commentSheets=new ArrayList<>();
        final android.graphics.Rect commentBounds=new android.graphics.Rect();
        final ArrayList<View> visibleLoupes=new ArrayList<>();
        final Map<View,NavigationItemVisibility> loupeMasks=new IdentityHashMap<>();
        final LiquidGlassCounters counts=new LiquidGlassCounters();
        long performanceAt=android.os.SystemClock.uptimeMillis();
        String lastPerformance;
        final Set<View> rejectedLayouts=Collections.newSetFromMap(new IdentityHashMap<>());
        final Map<View,Long> clearanceRejected=new IdentityHashMap<>();
        final ArrayList<View> navigation=new ArrayList<>();
        final Set<View> previouslyDrawableNavigation=Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<View> hiddenRevealControls=Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<View> revealControls=Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<View> maskedRevealControls=Collections.newSetFromMap(new IdentityHashMap<>());
        View hiddenDock,revealingDock;
        boolean revealInventoryDirty;
        final Runnable finishReveal=this::finishControlReveal;
        final ArrayList<View> motionCandidates=new ArrayList<>();
        int viewportWidth=-1,viewportHeight=-1;
        final Set<String> loggedTargets=new java.util.HashSet<>();
        final java.util.function.BiConsumer<Float,Float> lightCallback=(x,y)->{
            for(Binding binding:bindings.values())binding.glass.setLight(x,y);
        };
        ViewTreeObserver observer;boolean disposed,loggedOpaque,loggedBudget,scanScheduled,scanNeedsDiscovery;View source;
        boolean followSelectedFeed, verifiedFeedSource;
        boolean slowCapture;
        final android.graphics.Rect feedVisible=new android.graphics.Rect();
        LiquidGlassTargets.TreeSnapshot treeSnapshot;
        String lastSummary="",lastMotionState="",lastClearanceGeometry="",lastClearanceScope="";
        long lastClearanceGeometryAt;
        long cancelledDraws;int drawCancelStreak;
        boolean clearanceGeometryScheduled;
        final Runnable reportClearanceGeometry=this::emitClearanceGeometry;
        final Runnable scan=()->{
            scanScheduled=false;
            boolean discover=scanNeedsDiscovery || treeSnapshot==null;
            scanNeedsDiscovery=false;
            refresh(discover);
        };
        final Runnable capture=new Runnable(){@Override public void run(){
            slowCapture=false;
            if(disposed || source==null && !followSelectedFeed)return;
            if(Build.VERSION.SDK_INT<33){
                backdrop.refresh();
                return;
            }
            if(root.isShown() && foregroundWindow(Monitor.this)){
                FeedVideoFraming.GlassFeed selected=followSelectedFeed?syncSelectedFeedSource():null;
                if(source!=null)backdrop.refresh(pausedFrame,selected);
            }
            if(disposed)return;
            long delay=backdrop.nextPollMillis();
            slowCapture=delay>LiquidGlassBackdrop.POLL_MS;
            main.postDelayed(this,delay);
        }};
        void wakeCapture(){
            if(!slowCapture || disposed)return;
            slowCapture=false;
            main.removeCallbacks(capture);
            main.post(capture);
        }
        Monitor(View root,Activity owner){this.root=root;this.owner=owner;backdrop=new LiquidGlassBackdrop(root,log,counts);
            motion=new LiquidGlassMotion(root.getContext(),counts);customization=new HomeUiCustomization(root,options,log,true);
            clearance=new NavigationGlassClearance(root,view->motion.restingBounds(view,root),
                    (view,depth)->motion.restingBounds(view,root,depth),counts);}
        void attach() {
            root.addOnAttachStateChangeListener(this);observer=root.getViewTreeObserver();
            observer.addOnGlobalLayoutListener(this);observer.addOnScrollChangedListener(this);
            observer.addOnWindowFocusChangeListener(this);observer.addOnPreDrawListener(this);refresh();
        }
        @Override public void onGlobalLayout(){revealInventoryDirty=true;schedule();}
        @Override public void onScrollChanged(){wakeCapture();schedule(false);}
        @Override public boolean onPreDraw() {
            if(disposed)return true;
            counts.preDraws++;
            try {
                syncViewport();
                customization.sync();
                boolean changed=bindRevealedNavigation(),layoutChanged=changed;
                for(java.util.Iterator<Map.Entry<View,Binding>> iterator=bindings.entrySet().iterator();iterator.hasNext();) {
                    Map.Entry<View,Binding> entry=iterator.next();
                    View view=entry.getKey();
                    Binding binding=entry.getValue();
                    if(!LiquidGlassTargets.geometrySafe(view,root,binding.floating,
                            root==owner.getWindow().getDecorView())) {
                        if(binding.floating && root.isLaidOut() && view.isLaidOut() && view.getWidth()>0 && view.getHeight()>0
                                && rejectedLayouts.add(view))log.accept("liquid_glass: navigation_layout_fallback=viewport_bounds");
                        removeBinding(binding);iterator.remove();changed=true;layoutChanged|=binding.floating;
                    } else if(!binding.floating) {
                        if(!binding.owned()){
                            // Comments and profiles can swap their native backgrounds while changing state.
                            removeBinding(binding);
                            if(LiquidGlassSurfaces.matches(view))entry.setValue(createBinding(view,false));
                            else iterator.remove();
                        }
                    } else {
                        layoutChanged|=binding.refreshLayout(customization.navigationLabelCandidates(),motionMargin());
                        String capacity=binding.topCapacityDiagnostic();
                        if(!"result=not_top".equals(capacity) && !capacity.equals(binding.lastTopCapacityReport)) {
                            binding.lastTopCapacityReport=capacity;
                            log.accept("liquid_glass: navigation_top_capacity;"+capacity);
                        }
                        binding.syncNavigationBackground();
                    }
                }
                customization.commentSheetVisible(syncCommentSheets());
                syncCommentBackgrounds();
                if(!bindings.isEmpty())backdrop.prepareForDraw();
                if(slowCapture && !backdrop.isDecorativeSample()){
                    AutoPlayHook player=playback==null?null:playback.get();
                    if(player==null || !player.stillPaused(backdrop.pausedSample()))wakeCapture();
                }
                layoutChanged|=syncClearance();
                updateControlReveal(layoutChanged);
                if(changed)updateMotion();
                if(layoutChanged){cancelledDraws++;drawCancelStreak++;counts.drawCancels++;}else drawCancelStreak=0;
                return !layoutChanged;
            } catch(RuntimeException|LinkageError failure) {
                log.accept("liquid_glass: window_disabled="+failure.getClass().getSimpleName());close();updateMotion();
            }
            return true;
        }
        @Override public void onWindowFocusChanged(boolean focused) {
            if(!focused && revealingDock!=null)finishControlReveal();
            slowCapture=false;
            main.removeCallbacks(capture);if(focused && (source!=null || followSelectedFeed))capture.run();updateMotion();
        }
        void schedule(){schedule(true);}
        void schedule(boolean discovery) {
            if(disposed)return;
            scanNeedsDiscovery|=discovery;
            if(scanScheduled)return;
            scanScheduled=true;main.postDelayed(scan,100);
        }
        int motionMargin(){return settings.gravity?Math.round(10*root.getResources().getDisplayMetrics().density):0;}
        void syncViewport() {
            if(viewportWidth!=root.getWidth() || viewportHeight!=root.getHeight()) {
                viewportWidth=root.getWidth();viewportHeight=root.getHeight();rejectedLayouts.clear();clearanceRejected.clear();
            }
        }
        private boolean isDrawableNavigation(View view) {
            return view.getVisibility()==View.VISIBLE && view.isAttachedToWindow() && view.isLaidOut()
                    && view.getWidth()>0 && view.getHeight()>0;
        }
        boolean bindRevealedNavigation() {
            if(treeSnapshot==null || treeSnapshot.truncated || navigation.size()>LiquidGlassTargets.MAX_TARGETS)return false;
            boolean revealed=false;
            for(View view:navigation) {
                if(!isDrawableNavigation(view)){previouslyDrawableNavigation.remove(view);continue;}
                if(previouslyDrawableNavigation.add(view) && !bindings.containsKey(view) && !rejectedLayouts.contains(view)
                        && !clearanceRejected.containsKey(view) && withinRoot(view))revealed=true;
            }
            if(!revealed)return false;
            // A dock restored from GONE must not wait for discovery to apply the glass layout.
            return syncBindings(LiquidGlassTargets.select(root,treeSnapshot,root==owner.getWindow().getDecorView()),true);
        }
        private void updateControlReveal(boolean layoutChanged) {
            if(Build.VERSION.SDK_INT<29)return;
            View dock=null;
            if(root==owner.getWindow().getDecorView() && treeSnapshot!=null && !treeSnapshot.truncated
                    && navigation.size()<=LiquidGlassTargets.MAX_TARGETS) {
                for(View view:navigation)if(HomeUiHostContract.isBottomNavigation(view)
                        && view.isAttachedToWindow() && withinRoot(view)) {
                    if(dock!=null){dock=null;break;}
                    dock=view;
                }
            }
            if(dock==null) {
                if(hiddenDock!=null || revealingDock!=null){hiddenDock=null;finishControlReveal();}
                return;
            }
            if(!dock.isShown() || dock.getAlpha()<=0) {
                if(revealingDock!=null)finishControlReveal();
                if(hiddenDock!=dock || revealInventoryDirty) {
                    hiddenDock=dock;revealInventoryDirty=false;
                    clearance.rememberHiddenControls(hiddenRevealControls);
                }
                return;
            }
            if(revealingDock!=null && revealingDock!=dock)finishControlReveal();
            if(hiddenDock!=null && hiddenDock!=dock){hiddenDock=null;hiddenRevealControls.clear();}
            if(hiddenDock==dock && bindings.containsKey(dock)) {
                hiddenDock=null;
                if(!hiddenRevealControls.isEmpty()) {
                    revealingDock=dock;
                    main.postDelayed(finishReveal,REVEAL_TIMEOUT_MS);
                }
            }
            if(revealingDock!=dock)return;
            if(!layoutChanged && !clearance.awaitingTargetLayout()) {
                finishControlReveal();return;
            }
            if(layoutChanged)return; // This draw was already cancelled by the normal layout path.
            clearance.retainRevealingControls(hiddenRevealControls,revealControls);
            for(java.util.Iterator<View> it=maskedRevealControls.iterator();it.hasNext();) {
                View view=it.next();
                if(!revealControls.contains(view)) {
                    restoreRevealAlpha(view);
                    it.remove();
                }
            }
            for(View view:revealControls)if(view.getTransitionAlpha()==1f && !maskedRevealControls.contains(view)) {
                // Keep logical alpha and visibility intact for clearance and native touch routing.
                maskedRevealControls.add(view);
                view.setTransitionAlpha(0f);
            }
        }
        private void finishControlReveal() {
            main.removeCallbacks(finishReveal);
            if(Build.VERSION.SDK_INT>=29)for(View view:maskedRevealControls)restoreRevealAlpha(view);
            maskedRevealControls.clear();revealControls.clear();hiddenRevealControls.clear();revealingDock=null;
        }
        @androidx.annotation.RequiresApi(29)
        private void restoreRevealAlpha(View view) {
            try {if(view.getTransitionAlpha()==0f)view.setTransitionAlpha(1f);}
            catch(RuntimeException | LinkageError ignored){/* Do not escape a delayed cleanup into the host. */}
        }
        boolean syncClearance() {
            clearance.setProgressMotionMargin(motionMargin());
            counts.clearanceChecks++;
            boolean changed=clearance.sync(navigation);
            Set<View> blocked=clearance.blockedViews();
            long revision=clearance.inputRevision();
            if(!changed && clearance.retryReady())for(java.util.Iterator<Map.Entry<View,Long>> iterator=clearanceRejected.entrySet().iterator();iterator.hasNext();) {
                Map.Entry<View,Long> rejected=iterator.next();
                if(rejected.getValue()!=revision && !blocked.contains(rejected.getKey())){iterator.remove();counts.clearanceRetries++;schedule();}
            }
            boolean restored=false;
            for(View view:blocked) {
                Binding binding=bindings.get(view);
                if(binding!=null && !binding.clearanceFallback) {
                    binding.layout.close();binding.clearanceFallback=true;
                    clearanceRejected.put(view,revision);restored=true;changed=true;
                    log.accept("liquid_glass: navigation_clearance_fallback=native_geometry;"+clearance.fallbackDetail());
                }
            }
            if(restored){counts.clearanceChecks++;changed|=clearance.sync(navigation);updateMotion();}
            if(changed)counts.clearanceWrites++;
            scheduleClearanceGeometry();
            return changed;
        }
        void reportPerformance() {
            String summary=counts.summary();
            if(!summary.equals(lastPerformance)){
                lastPerformance=summary;
                log.accept("liquid_glass: performance;"+summary);
            }
        }
        void scheduleClearanceGeometry() {
            if(disposed)return;
            long now=android.os.SystemClock.uptimeMillis();
            if(now-performanceAt>=10_000){performanceAt=now;reportPerformance();}
            if(clearance.windowProgressCount()==0)return;
            long elapsed=now-lastClearanceGeometryAt;
            if(elapsed>=1000) {
                main.removeCallbacks(reportClearanceGeometry);reportClearanceGeometry.run();
            } else if(!clearanceGeometryScheduled) {
                // Preserve the last sample even when drawing stops inside the one-second throttle interval.
                clearanceGeometryScheduled=true;main.postDelayed(reportClearanceGeometry,1000-elapsed);
            }
        }
        void emitClearanceGeometry() {
            clearanceGeometryScheduled=false;
            if(disposed || clearance.windowProgressCount()==0)return;
            lastClearanceGeometryAt=android.os.SystemClock.uptimeMillis();
            try {
                String geometry="draw_cancelled_total="+cancelledDraws+";draw_cancel_streak="+drawCancelStreak
                        +";"+clearance.geometrySummary(navigation);
                if(!geometry.equals(lastClearanceGeometry)) {
                    lastClearanceGeometry=geometry;log.accept("liquid_glass: progress_geometry;"+geometry);
                }
                String scope=clearance.scopeDiagnostic();
                if(!scope.equals(lastClearanceScope)) {
                    lastClearanceScope=scope;log.accept("liquid_glass: progress_layout_scope;"+scope);
                }
            } catch(RuntimeException|LinkageError ignored) { /* Diagnostics must not fail a rebuilding host window. */ }
        }
        void refresh(){refresh(true);}
        void refresh(boolean discover) {
            if(disposed || !settings.enabled)return;
            boolean structural=discover || treeSnapshot==null;
            if(structural)scanNeedsDiscovery=false;
            try {
                syncViewport();
                if(structural) {
                    revealInventoryDirty=true;
                    treeSnapshot=LiquidGlassTargets.snapshot(root);
                    customization.refresh(treeSnapshot);
                    // A cached sheet can reappear before its glass background is bound again.
                    if(treeSnapshot.truncated)commentSheets.removeIf(view->!withinRoot(view));
                    else {
                        commentSheets.clear();
                        for(View panel:treeSnapshot.panels)
                            if(LiquidGlassCommentSurfaces.isSheet(panel))commentSheets.add(panel);
                        navigation.clear();
                        for(View node:treeSnapshot.nodes)if(node!=root && LiquidGlassTargets.floating(node))navigation.add(node);
                        previouslyDrawableNavigation.retainAll(navigation);
                        clearance.discover(treeSnapshot.nodes);
                    }
                } else {
                    customization.sync();
                }
                motionCandidates.clear();
                if(settings.gravity)motionCandidates.addAll(LiquidGlassTargets.motionTargets(root,treeSnapshot));
                LiquidGlassTargets.Selection selection=LiquidGlassTargets.select(root,treeSnapshot,
                        root==owner.getWindow().getDecorView());
                if(!loggedBudget && (selection.treeLimited || selection.targetLimited)) {
                    loggedBudget=true;log.accept("liquid_glass: coverage_limited="+(selection.treeLimited?"tree_budget":"surface_budget"));
                }
                boolean incomplete=selection.treeLimited || selection.targetLimited;
                syncBindings(selection,!structural);
                syncCommentBackgrounds();
                for(Binding binding:bindings.values())if(!binding.floating){
                    binding.glass.refreshTone();
                    binding.glass.setLayeredPanel(insideSidebarPanel(binding.view));
                }
                if(navigation.size()<=LiquidGlassTargets.MAX_TARGETS)for(View view:navigation) {
                    if(isDrawableNavigation(view))previouslyDrawableNavigation.add(view);
                    else previouslyDrawableNavigation.remove(view);
                }
                for(Binding binding:bindings.values())if(binding.floating)
                    binding.refreshLayout(customization.navigationLabelCandidates(),motionMargin());
                syncClearance();
                View next=null;
                View selectedFeed=null;
                ProfileSource profile=null;
                boolean commentVisible=syncCommentSheets();
                customization.commentSheetVisible(commentVisible);
                if(!bindings.isEmpty()) {
                    android.graphics.Rect visible=new android.graphics.Rect();
                    long area=0;
                    if(!incomplete && !commentVisible)profile=profileBackdrop(visible);
                    if(profile!=null){
                        next=profile.source();
                    }else if(incomplete) {
                        if(visibleBackdrop(source,visible))next=source;
                    }else{
                        selectedFeed=FeedVideoFraming.glassMedia(root);
                        if(visibleBackdrop(selectedFeed,visible))next=selectedFeed;
                        if(next==null)for(View node:treeSnapshot.nodes){
                            if(LiquidGlassTargets.opaque(node) && !loggedOpaque){
                                log.accept("liquid_glass: opaque_renderer_compatibility_only="+node.getClass().getName());
                                loggedOpaque=true;
                            }
                            if(LiquidGlassTargets.isMedia(node) && visibleBackdrop(node,visible)){
                                long candidate=(long)visible.width()*visible.height();
                                if(candidate>area){next=node;area=candidate;}
                            }
                        }
                    }
                    if(profile==null && next==null && !incomplete && !commentVisible)for(View node:treeSnapshot.nodes){
                        if(LiquidGlassProfileSurfaces.isBackdropImage(node) && visibleBackdrop(node,visible)){
                            long candidate=(long)visible.width()*visible.height();
                            if(candidate>area){next=node;area=candidate;}
                        }
                    }
                    if(profile==null && next==null && root!=owner.getWindow().getDecorView()) {
                        Monitor underlying=windows.get(owner.getWindow().getDecorView());
                        if(underlying!=null && !underlying.disposed && underlying.visibleBackdrop(underlying.source,visible))next=underlying.source;
                    }
                }
                boolean follow=!bindings.isEmpty() && !incomplete && profile==null
                        && root==owner.getWindow().getDecorView() && HostAdaptation.is413Or417();
                boolean trackingChanged=followSelectedFeed!=follow;
                followSelectedFeed=follow;
                verifiedFeedSource=selectedFeed!=null && selectedFeed==next;
                if(bindSource(next,profile==null?null:profile.photo()) || trackingChanged){
                    main.removeCallbacks(capture);
                    if(source!=null || followSelectedFeed)capture.run();
                }
                String summary="window="+root.getClass().getSimpleName()+";size="+root.getWidth()+"x"+root.getHeight()
                        +";surfaces="+bindings.size()+";source="+(source==null?"none":source.getClass().getSimpleName())
                        +";page_progress="+clearance.windowProgressCount();
                if(!summary.equals(lastSummary)){lastSummary=summary;log.accept(summary);}
                updateMotion();
            } catch(RuntimeException|LinkageError failure){
                log.accept("liquid_glass: window_disabled="+failure.getClass().getSimpleName());close();updateMotion();
            }
        }
        private boolean bindSource(View next,View photo) {
            boolean changed=next!=source || !backdrop.owns(next);
            if(changed){
                source=next;
                backdrop.setSource(next);
                if(root==owner.getWindow().getDecorView())for(Monitor peer:windows.values()){
                    if(peer!=this && peer.owner==owner)peer.schedule();
                }
            }
            return backdrop.setProfilePhoto(photo) || changed;
        }
        private FeedVideoFraming.GlassFeed syncSelectedFeedSource() {
            // Playback can swap its renderer without a global layout or scroll callback.
            FeedVideoFraming.GlassFeed selected=FeedVideoFraming.glassFeed(root);
            if(selected!=null && visibleBackdrop(selected.render(),feedVisible)){
                bindSource(selected.render(),null);
                verifiedFeedSource=true;
                return selected;
            }else if(verifiedFeedSource){
                bindSource(null,null);
                verifiedFeedSource=false;
            }
            return null;
        }
        boolean syncBindings(LiquidGlassTargets.Selection selection,boolean cached) {
            boolean incomplete=selection.treeLimited || selection.targetLimited,changed=false;
            for(java.util.Iterator<Map.Entry<View,Binding>> it=bindings.entrySet().iterator();it.hasNext();) {
                Map.Entry<View,Binding> entry=it.next();View view=entry.getKey();Binding binding=entry.getValue();
                if(!binding.owned()
                        || (incomplete ? !view.isAttachedToWindow() || !withinRoot(view) : !selection.targets.containsKey(view))
                        || binding.clearanceFallback && !clearanceRejected.containsKey(view)) {
                    removeBinding(binding);it.remove();changed=true;
                }
            }
            int[] remaining=cached?new int[]{MAX_CACHED_NAVIGATION_NODES}:null;
            if(!incomplete)for(Map.Entry<View,Boolean> target:selection.targets.entrySet()) {
                View view=target.getKey();
                if(bindings.containsKey(view) || rejectedLayouts.contains(view) || clearanceRejected.containsKey(view))continue;
                if(cached && (!withinRoot(view) || target.getValue()
                        && (!isDrawableNavigation(view) || !navigationSubtreeSafe(view,0,remaining))))continue;
                bindings.put(view,createBinding(view,target.getValue()));changed=true;
                String observation="class="+view.getClass().getName()+";id="+Integer.toHexString(view.getId())
                        +";size="+view.getWidth()+"x"+view.getHeight()+";floating="+target.getValue();
                if(loggedTargets.size()<32 && loggedTargets.add(observation))log.accept(observation);
            }
            return changed;
        }
        private boolean navigationSubtreeSafe(View view,int depth,int[] remaining) {
            // A hidden dock can acquire media after the cached window snapshot was taken.
            if(view==null || --remaining[0]<0 || depth>40 || LiquidGlassTargets.isMedia(view)
                    || LiquidGlassTargets.opaque(view))return false;
            if(view instanceof android.view.ViewGroup) {
                android.view.ViewGroup group=(android.view.ViewGroup)view;
                int count=group.getChildCount();
                if(count>remaining[0])return false;
                for(int i=0;i<count;i++)if(!navigationSubtreeSafe(group.getChildAt(i),depth+1,remaining))return false;
            }
            return true;
        }
        private Binding createBinding(View view,boolean floating){
            Binding binding=new Binding(view,floating,backdrop);
            if(!floating && LiquidGlassCommentSurfaces.canContainCoveringRow(view))commentContainers.add(binding);
            return binding;
        }
        private void removeBinding(Binding binding){
            commentContainers.remove(binding);
            binding.close();
        }
        private void syncCommentBackgrounds() {
            for(int i=0;i<commentContainers.size();i++){
                Binding binding=commentContainers.get(i);
                counts.commentChecks++;
                View covering=LiquidGlassCommentSurfaces.coveringRow(binding.view,binding.original);
                Binding row=bindings.get(covering);
                if(binding.setCovered(row!=null && row.view.getBackground()==row.applied))counts.commentWrites++;
            }
        }
        private boolean insideSidebarPanel(View view) {
            if(!LiquidGlassSidebarSurfaces.matches(view) || LiquidGlassSidebarSurfaces.isPanel(view))return false;
            for(View parent=LiquidGlassSurfaces.parent(view);parent!=null && parent!=root;
                    parent=LiquidGlassSurfaces.parent(parent)){
                if(!LiquidGlassSidebarSurfaces.isPanel(parent))continue;
                Binding panel=bindings.get(parent);
                return panel!=null && panel.view.getBackground()==panel.applied;
            }
            return false;
        }
        private boolean syncCommentSheets() {
            visibleLoupes.clear();
            boolean visible=false;
            // The first draw can precede background discovery. A native page can also use its own drawable.
            if(!feedLoupes.isEmpty())for(var entry:feedLoupes.entrySet()) {
                ImageView icon=entry.getKey();
                if(!entry.getValue() || icon==null || icon.getRootView()!=root)continue;
                View sheet=LiquidGlassCommentSurfaces.loupeSheet(icon);
                if(sheet==null || !visibleCommentSheet(sheet))continue;
                visible=true;
                visibleLoupes.add((View)icon.getParent());
            }
            int nativeCount=visibleLoupes.size();
            for(int i=0;i<commentSheets.size();i++) {
                View sheet=commentSheets.get(i);
                if(!visibleCommentSheet(sheet))continue;
                visible=true;
                ImageView icon=LiquidGlassCommentSurfaces.pageLoupe(sheet);
                if(icon!=null && !feedLoupes.containsKey(icon) && customization.ownsSearchDrawable(icon.getDrawable()))
                    visibleLoupes.add((View)icon.getParent());
            }
            if(!loupeMasks.isEmpty())for(var it=loupeMasks.entrySet().iterator();it.hasNext();) {
                var entry=it.next();
                if(!visibleLoupes.contains(entry.getKey())) {entry.getValue().close();it.remove();}
            }
            for(int i=0;i<visibleLoupes.size();i++) {
                // Native touch delegates check isShown(). Keep measurements and respect native GONE transitions.
                loupeMasks.computeIfAbsent(visibleLoupes.get(i),NavigationItemVisibility::new).hide(true);
            }
            if(!reportedFeedLoupe && nativeCount>0) {
                reportedFeedLoupe=true;
                log.accept("liquid_glass: comment_loupe=masked_feed");
            }
            if(!reportedPageLoupe && visibleLoupes.size()>nativeCount) {
                reportedPageLoupe=true;
                log.accept("liquid_glass: comment_loupe=masked_shared_icon");
            }
            return visible;
        }
        private boolean visibleCommentSheet(View sheet) {
            if(!sheet.isAttachedToWindow())return false;
            View view=sheet;
            for(int depth=0;view!=null && depth<=64;depth++){
                if(view.getVisibility()!=View.VISIBLE || view.getAlpha()<=0f
                        || Build.VERSION.SDK_INT>=29 && view.getTransitionAlpha()<=0f)return false;
                if(view==root)return sheet.getGlobalVisibleRect(commentBounds);
                view=LiquidGlassSurfaces.parent(view);
            }
            return false;
        }
        private ProfileSource profileBackdrop(android.graphics.Rect visible) {
            View selectedAnchor=null;
            long maxAnchorArea=0;
            for(Binding binding:bindings.values()){
                if(!binding.profileAnchor || !visibleBackdrop(binding.view,visible))continue;
                long area=(long)visible.width()*visible.height();
                if(area>maxAnchorArea){selectedAnchor=binding.view;maxAnchorArea=area;}
            }
            View owner=LiquidGlassProfileSurfaces.profileOwner(selectedAnchor);
            if(owner==null)return null;
            View bestImage=null,gradient=null;
            long maxArea=0;
            for(View node:treeSnapshot.nodes){
                boolean photo=LiquidGlassProfileSurfaces.isBackdropImage(node);
                if(!photo && !LiquidGlassProfileSurfaces.isBackdropGradient(node))continue;
                if(LiquidGlassProfileSurfaces.profileOwner(node)!=owner || !node.isAttachedToWindow() || !node.isShown())continue;
                if(photo){
                    if(!visibleBackdrop(node,visible))continue;
                    long area=(long)visible.width()*visible.height();
                    if(area>maxArea){bestImage=node;maxArea=area;}
                }else gradient=node;
            }
            if(gradient!=null)return new ProfileSource(gradient,bestImage);
            if(bestImage!=null)return new ProfileSource(bestImage,null);
            if(source!=null && source.isAttachedToWindow() && source.isShown()
                    && (LiquidGlassProfileSurfaces.isBackdropImage(source)
                    || LiquidGlassProfileSurfaces.isBackdropGradient(source))
                    && LiquidGlassProfileSurfaces.profileOwner(source)==owner)return new ProfileSource(source,null);
            return new ProfileSource(null,null);
        }
        private boolean visibleBackdrop(View view,android.graphics.Rect visible) {
            return view!=null && view.isAttachedToWindow() && withinRoot(view) && view.isShown() && view.getGlobalVisibleRect(visible);
        }
        private boolean withinRoot(View view) {
            for(int depth=0;view!=null && depth<=64;depth++) {
                if(view==root)return true;
                view=view.getParent() instanceof View?(View)view.getParent():null;
            }
            return false;
        }
        @Override public void onViewAttachedToWindow(View view){observer=root.getViewTreeObserver();schedule();}
        @Override public void onViewDetachedFromWindow(View view){close();known.remove(root);updateMotion();}
        @Override public void close() {
            if(disposed)return;disposed=true;main.removeCallbacks(scan);main.removeCallbacks(capture);main.removeCallbacks(reportClearanceGeometry);
            hiddenDock=null;finishControlReveal();
            scanScheduled=false;scanNeedsDiscovery=false;clearanceGeometryScheduled=false;treeSnapshot=null;
            root.removeOnAttachStateChangeListener(this);
            ViewTreeObserver live=observer!=null && observer.isAlive()?observer:root.getViewTreeObserver();
            if(live.isAlive()){live.removeOnGlobalLayoutListener(this);live.removeOnScrollChangedListener(this);
                live.removeOnWindowFocusChangeListener(this);live.removeOnPreDrawListener(this);}
            motion.close();clearance.close();for(Binding binding:bindings.values())binding.close();bindings.clear();
            for(NavigationItemVisibility mask:loupeMasks.values())mask.close();
            loupeMasks.clear();visibleLoupes.clear();
            commentContainers.clear();commentSheets.clear();
            if(counts.preDraws>0 || counts.clearanceChecks>0)reportPerformance();
            navigation.clear();previouslyDrawableNavigation.clear();motionCandidates.clear();rejectedLayouts.clear();clearanceRejected.clear();customization.close();backdrop.close();windows.remove(root);
        }
    }

    private record ProfileSource(View source,View photo) { }

    static final class Binding implements AutoCloseable {
        final View view;final Drawable original,applied;final LiquidGlassDrawable glass;
        final boolean floating,profileAnchor;
        final int left,top,right,bottom;final NavigationBackground navigationBackground;
        final NavigationGlassLayout layout;
        private Drawable coveredMarker;
        boolean clearanceFallback;
        String lastTopCapacityReport;
        @android.annotation.SuppressLint("ResourceType") // ID verified in the original 41.0.0 APK, not module R.
        Binding(View view,boolean floating,LiquidGlassBackdrop backdrop) {
            this.view=view;this.floating=floating;
            profileAnchor=!floating && LiquidGlassProfileSurfaces.foregroundScope(view)!=null;
            original=view.getBackground();left=view.getPaddingLeft();top=view.getPaddingTop();
            right=view.getPaddingRight();bottom=view.getPaddingBottom();
            glass=new LiquidGlassDrawable(view,floating,backdrop);Drawable surface=glass;
            if(original instanceof RippleDrawable && original.getConstantState()!=null) {
                RippleDrawable ripple=(RippleDrawable)original.getConstantState().newDrawable(view.getResources()).mutate();
                boolean replaced=false;
                for(int i=0;i<ripple.getNumberOfLayers();i++)if(ripple.getId(i)!=android.R.id.mask) {
                    ripple.setDrawable(i,surface);replaced=true;break;
                }
                surface=replaced?ripple:new LayerDrawable(new Drawable[]{surface,original});
            } else if(original!=null && original.isStateful())surface=new LayerDrawable(new Drawable[]{surface,original});
            applied=surface;view.setBackground(applied);view.setPadding(left,top,right,bottom);
            layout=floating?new NavigationGlassLayout(view,LiquidGlassTargets.hasClass(view,
                    "com.ss.android.ugc.aweme.homepage.tab.top.ui.titlebar.MainTitleBar"),backdrop.counts):null;
            View background=floating && HomeUiHostContract.isBottomNavigation(view)
                    ?HomeUiHostContract.find(view,0x7f0a1435):null;
            navigationBackground=background instanceof ImageView?new NavigationBackground(background):null;
            syncNavigationBackground();
        }
        boolean owned(){return view.getBackground()==applied || coveredMarker!=null && view.getBackground()==coveredMarker;}
        boolean setCovered(boolean covered) {
            if(covered){
                if(view.getBackground()!=applied)return false;
                if(coveredMarker==null)coveredMarker=new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT);
                setBackgroundPreservingPadding(view,coveredMarker);
            }else if(coveredMarker!=null && view.getBackground()==coveredMarker){
                setBackgroundPreservingPadding(view,applied);
            }else return false;
            return true;
        }
        boolean refreshLayout(java.util.Collection<android.widget.TextView> labels,int edge){return layout!=null && layout.refresh(labels,edge);}
        String topCapacityDiagnostic(){return layout==null?"result=not_top":layout.topCapacityDiagnostic();}
        void syncNavigationBackground() {
            if(navigationBackground!=null && owned())navigationBackground.sync();
        }
        private static void setBackgroundPreservingPadding(View view,Drawable background) {
            int l=view.getPaddingLeft(),t=view.getPaddingTop(),r=view.getPaddingRight(),b=view.getPaddingBottom();
            view.setBackground(background);view.setPadding(l,t,r,b);
        }
        @Override public void close() {
            if(layout!=null)layout.close();
            if(owned()) {
                int l=view.getPaddingLeft(),t=view.getPaddingTop(),r=view.getPaddingRight(),b=view.getPaddingBottom();
                view.setBackground(original);view.setPadding(l,t,r,b);
            }
            if(navigationBackground!=null)navigationBackground.close();
            glass.close();
        }
    }
    static final class NavigationBackground implements AutoCloseable {
        final View view;final Drawable marker=new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT);
        Drawable original;
        NavigationBackground(View view){this.view=view;sync();}
        void sync(){if(view.getBackground()==marker)return;original=view.getBackground();Binding.setBackgroundPreservingPadding(view,marker);}
        @Override public void close(){if(view.getBackground()==marker)Binding.setBackgroundPreservingPadding(view,original);}
    }
    @Override public void onActivityCreated(Activity activity,Bundle state) { }
    @Override public void onActivityStarted(Activity activity) { }
    @Override public void onActivityStopped(Activity activity) { }
    @Override public void onActivitySaveInstanceState(Activity activity,Bundle state) { }
}
