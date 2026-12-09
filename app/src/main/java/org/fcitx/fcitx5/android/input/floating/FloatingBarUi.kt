/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.floating

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.InputFeedbacks
import org.fcitx.fcitx5.android.data.prefs.AppPrefs
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.data.theme.ThemeManager
import org.fcitx.fcitx5.android.utils.alpha
import org.fcitx.fcitx5.android.utils.borderlessRippleDrawable
import org.fcitx.fcitx5.android.utils.circlePressHighlightDrawable
import splitties.dimensions.dp
import splitties.views.backgroundColor
import splitties.views.dsl.constraintlayout.after
import splitties.views.dsl.constraintlayout.before
import splitties.views.dsl.constraintlayout.centerHorizontally
import splitties.views.dsl.constraintlayout.centerVertically
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.leftOfParent
import splitties.views.dsl.constraintlayout.matchConstraints
import splitties.views.dsl.constraintlayout.rightOfParent
import splitties.views.dsl.constraintlayout.topOfParent
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add
import splitties.views.dsl.core.frameLayout
import splitties.views.dsl.core.imageView
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.core.view
import splitties.views.imageResource
import splitties.views.padding

enum class FloatingResizeCorner {
    TopLeft,
    TopRight,
    BottomLeft,
    BottomRight
}

class FloatingBarUi(
    override val ctx: Context,
    private val theme: Theme
) : Ui {

    companion object {
        const val HEIGHT = 28
    }

    var onDockClick: (() -> Unit)? = null
    var onToggleResizeOverlay: (() -> Unit)? = null
    var onMoveStart: (() -> Unit)? = null
    var onMoveBy: ((dx: Float, dy: Float) -> Unit)? = null
    var onMoveEnd: ((cancelled: Boolean) -> Unit)? = null

    private val disableAnimation by AppPrefs.getInstance().advanced.disableAnimation

    private val pillDrawable = GradientDrawable().apply {
        cornerRadius = ctx.dp(2f)
        setColor(theme.altKeyTextColor.alpha(0.55f))
    }

    private val pillView = view(::View) {
        background = pillDrawable
    }

    private val dockButton = barActionButton(
        R.drawable.ic_baseline_vertical_align_bottom_24,
        ctx.getString(R.string.exit_floating_keyboard)
    ).apply {
        setOnClickListener {
            InputFeedbacks.hapticFeedback(this)
            onDockClick?.invoke()
        }
    }

    private val resizeButton = barActionButton(
        R.drawable.ic_baseline_open_in_full_24,
        ctx.getString(R.string.resize_floating_keyboard)
    ).apply {
        setOnClickListener {
            InputFeedbacks.hapticFeedback(this)
            onToggleResizeOverlay?.invoke()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private val moveHandle = frameLayout {
        add(pillView, lParams(dp(44), dp(4)) {
            gravity = Gravity.CENTER
        })
        var downRawX = 0f
        var downRawY = 0f
        setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    pillDrawable.setColor(theme.genericActiveBackgroundColor)
                    InputFeedbacks.hapticFeedback(v)
                    onMoveStart?.invoke()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    onMoveBy?.invoke(event.rawX - downRawX, event.rawY - downRawY)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    pillDrawable.setColor(theme.altKeyTextColor.alpha(0.55f))
                    onMoveEnd?.invoke(event.actionMasked == MotionEvent.ACTION_CANCEL)
                    true
                }
                else -> true
            }
        }
    }

    private val dividerLine = view(::View) {
        backgroundColor = theme.dividerColor.alpha(0.35f)
    }

    override val root = constraintLayout {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        backgroundColor =
            if (ThemeManager.prefs.keyBorder.getValue()) Color.TRANSPARENT
            else theme.barColor

        val barHeight = dp(HEIGHT)
        add(dividerLine, lParams(matchParent, dp(1)) {
            topOfParent()
            centerHorizontally()
        })
        add(dockButton, lParams(dp(38), barHeight) {
            leftOfParent()
            centerVertically()
        })
        add(resizeButton, lParams(dp(38), barHeight) {
            rightOfParent()
            centerVertically()
        })
        add(moveHandle, lParams(matchConstraints, barHeight) {
            after(dockButton)
            before(resizeButton)
            centerVertically()
        })
    }

    fun setResizeModeActive(active: Boolean) {
        val icon = resizeButton.getChildAt(0) as? ImageView ?: return
        icon.imageTintList = ColorStateList.valueOf(
            if (active) theme.genericActiveBackgroundColor else theme.altKeyTextColor
        )
    }

    private fun barActionButton(iconRes: Int, description: String) = frameLayout {
        contentDescription = description
        isClickable = true
        isFocusable = false
        background = if (disableAnimation) {
            circlePressHighlightDrawable(theme.keyPressHighlightColor)
        } else {
            borderlessRippleDrawable(theme.keyPressHighlightColor, dp(13))
        }
        val icon = imageView {
            isClickable = false
            isFocusable = false
            padding = dp(4)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            imageResource = iconRes
            imageTintList = ColorStateList.valueOf(theme.altKeyTextColor)
        }
        add(icon, lParams(dp(24), dp(24)) {
            gravity = Gravity.CENTER
        })
    }
}
