package com.douai.module.feature

import X.`1U7Q`
import android.content.Context
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.SurfaceControl
import android.view.SurfaceView
import com.ss.android.ugc.aweme.player.sdk.util.SurfaceControlContainer
import java.lang.ref.WeakReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class FeedPlaybackSurfaceTest {
    private lateinit var parent: SurfaceControl
    private lateinit var renderer: SurfaceView
    private lateinit var resolver: FeedPlaybackSurface
    private val textures = mutableListOf<SurfaceTexture>()
    private val surfaces = mutableListOf<Surface>()
    private val controls = mutableListOf<SurfaceControl>()

    @Before
    fun setUp() {
        `1U7Q`.LJFF.clear()
        parent = newControl()
        renderer = Renderer(RuntimeEnvironment.getApplication(), parent)
        resolver = checkNotNull(FeedPlaybackSurface.find(javaClass.classLoader))
    }

    @After
    fun tearDown() {
        `1U7Q`.LJFF.clear()
        surfaces.forEach(Surface::release)
        textures.forEach(SurfaceTexture::release)
        controls.forEach(SurfaceControl::release)
    }

    @Test
    fun registeredChildIsResolvedFromItsOuterSurface() {
        val outer = newSurface()
        val child = newSurface()
        val binding = register(outer, child)

        val buffer = checkNotNull(resolver.childBuffer(renderer, outer))
        assertSame(binding.mSurface, buffer.surface())
        assertNotSame(outer, buffer.surface())
        assertEquals(1080, buffer.width())
        assertEquals(1920, buffer.height())
    }

    @Test
    fun differentKeyAndDifferentParentCannotResolveTheChild() {
        val outer = newSurface()
        val unrelated = newSurface()
        val binding = register(outer, newSurface())

        assertNull(resolver.childBuffer(renderer, unrelated))

        binding.LIZ = newControl()
        assertNull(resolver.childBuffer(renderer, outer))
    }

    @Test
    fun hiddenOrUnattachedChildKeepsTheOuterSurfaceIneligible() {
        val outer = newSurface()
        val binding = register(outer, newSurface())

        binding.LJII = true
        assertPending(outer)
        binding.LJII = false
        binding.LJ = false
        assertPending(outer)
    }

    @Test
    fun changingNativeChildKeepsTheOuterKeyButChangesResolvedIdentity() {
        val outer = newSurface()
        val first = newSurface()
        val replacement = newSurface()
        val binding = register(outer, first)

        assertSame(first, resolver.childBuffer(renderer, outer)?.surface())
        binding.mSurface = replacement
        assertSame(replacement, resolver.childBuffer(renderer, outer)?.surface())
    }

    private fun assertPending(outer: Surface) {
        val pending = resolver.childBuffer(renderer, outer)
        assertNotNull("A known hidden mapping must still block the stale outer buffer", pending)
        assertNull(pending?.surface())
    }

    private fun register(outer: Surface, child: Surface) =
        SurfaceControlContainer().apply {
            LIZ = parent
            LIZJ = 1080
            LIZLLL = 1920
            LJ = true
            mSurface = child
            `1U7Q`.LJFF[outer] = WeakReference(this)
        }

    private fun newControl() =
        SurfaceControl.Builder().setName("feed renderer").build().also(controls::add)

    private fun newSurface(): Surface {
        val texture = SurfaceTexture(0).also(textures::add)
        return Surface(texture).also(surfaces::add)
    }

    private class Renderer(context: Context, private val control: SurfaceControl) : SurfaceView(context) {
        override fun getSurfaceControl(): SurfaceControl = control
    }
}
