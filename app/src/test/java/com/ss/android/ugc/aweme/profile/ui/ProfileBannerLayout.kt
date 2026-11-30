package com.ss.android.ugc.aweme.profile.ui

import X.`12jV`
import X.`12jd`
import android.content.Context
import android.widget.FrameLayout
import com.ss.android.ugc.aweme.profile.model.User

class ProfileBannerLayout(context: Context) : FrameLayout(context) {
    @JvmField var d: `12jd`? = null

    fun bind(user: User?) {
        val adapter = d ?: `12jd`().also { d = it }
        adapter.i = `12jV`(user)
    }
}
