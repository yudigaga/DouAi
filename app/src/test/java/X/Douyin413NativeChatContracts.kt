package X

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.constraintlayout.widget.ConstraintLayout
import com.douai.module.ui.HostProfileFixture

/** Host 413 view-only fixtures using the exact method and field names from the original DEX. */
class `10y9` {
    companion object {
        @JvmStatic fun LIZ(): Int = 0x7f0d1912
    }
}

class `10fZ` {
    companion object {
        @JvmStatic fun LIZIZ(): Int = `1Czy`.LIZIZ()
    }
}

class `10hQ` {
    companion object {
        @JvmStatic fun LIZ(context: Context): Drawable = `0Tqi`.LIZ(context)
    }
}

class `1i79`(@JvmField val LIZ: Int)

class `1i78` {
    companion object {
        @JvmStatic fun LIZ(self: Boolean): `1i79` = `1i79`(if (self) 0x7f083b07 else 0x7f083b04)
    }
}

class `10q6` {
    companion object {
        @JvmStatic fun LJII(drawable: GradientDrawable) = `0URm`.LJII(drawable)
    }
}

class `0Z0k` {
    companion object {
        @JvmStatic fun LIZ(context: Context, offset: Int, forceDoubleMargin: Boolean): Int =
            `14XH`.LIZ(context, offset, forceDoubleMargin)
    }
}

class `11CC` {
    companion object {
        @JvmStatic fun LJIIJ(): Boolean = `0UGJ`.LJIIJ()
    }
}

class `11N6` {
    companion object {
        @JvmStatic fun LIZIZ(parent: ViewGroup): ConstraintLayout = `0TQx`.LIZIZ(parent).apply {
            for (id in intArrayOf(0x7f0a6012, 0x7f0a464c, 0x7f0a5146, 0x7f0ab9a8)) {
                findViewById<View>(id).id = HostProfileFixture.id(context, id)
            }
        }
    }
}

class `1HCR` {
    companion object {
        @JvmStatic fun LIZJ(context: Context): FrameLayout = `1Cni`.LIZJ(context)
    }
}
