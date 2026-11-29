package com.example.harpapp

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.Animatable2
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

class ReloadSplashActivity : Activity() {
    private var mainActivityStarted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        val backgroundColor = getColor(R.color.splash_background)
        window.statusBarColor = backgroundColor
        window.navigationBarColor = backgroundColor

        val animation = resources.getDrawable(R.drawable.splash_harp_animated, theme)
        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageDrawable(animation)
        }
        val animationSize = (240 * resources.displayMetrics.density).toInt()
        val content = FrameLayout(this).apply {
            setBackgroundColor(backgroundColor)
            addView(
                image,
                FrameLayout.LayoutParams(
                    animationSize,
                    animationSize,
                    Gravity.CENTER
                )
            )
        }
        setContentView(content)

        if (animation is Animatable2) {
            animation.registerAnimationCallback(
                object : Animatable2.AnimationCallback() {
                    override fun onAnimationEnd(drawable: Drawable) {
                        startMainActivity()
                    }
                }
            )
            animation.start()
        } else {
            startMainActivity()
        }
    }

    private fun startMainActivity() {
        if (mainActivityStarted) return

        mainActivityStarted = true
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
