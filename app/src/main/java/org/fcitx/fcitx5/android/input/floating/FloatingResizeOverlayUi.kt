/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.floating

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.InputFeedbacks
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.utils.alpha
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.bottomOfParent
import splitties.views.dsl.constraintlayout.centerInParent
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.leftOfParent
import splitties.views.dsl.constraintlayout.rightOfParent
import splitties.views.dsl.constraintlayout.topOfParent
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add
import splitties.views.dsl.core.horizontalLayout
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.textView
import splitties.views.dsl.core.verticalLayout
import splitties.views.dsl.core.wrapContent
import splitties.views.gravityCenter

class FloatingResizeOverlayUi(
    override val ctx: Context,
    private val theme: Theme
) : Ui {

    var onMoveStart: (() -> Unit)? = null
    var onMoveBy: ((dx: Float, dy: Float) -> Unit)? = null
    var onMoveEnd: ((cancelled: Boolean) -> Unit)? = null
    var onResizeStart: ((FloatingResizeCorner) -> Unit)? = null
    var onResizeBy: ((FloatingResizeCorner, dx: Float, dy: Float) -> Unit)? = null
    var onResizeEnd: ((cancelled: Boolean) -> Unit)? = null
    var onResetClick: (() -> Unit)? = null
    var onDoneClick: (() -> Unit)? = null

    private val scaleLabel = textView {
        textSize = 13f
        gravity = gravityCenter
        setTextColor(theme.keyTextColor)
    }

    private val resetButton = textView {
        text = ctx.getString(R.string.reset)
        textSize = 13f
        gravity = gravityCenter
        setTextColor(theme.keyTextColor)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        background = GradientDrawable().apply {
            cornerRadius = dp(8f)
            setColor(theme.keyBackgroundColor)
            setStroke(dp(1), theme.dividerColor)
        }
        setOnClickListener {
            InputFeedbacks.hapticFeedback(this)
            onResetClick?.invoke()
        }
    }

    private val doneButton = textView {
        text = ctx.getString(R.string.done)
        textSize = 13f
        gravity = gravityCenter
        setTextColor(theme.genericActiveForegroundColor)
        setPadding(dp(14), dp(6), dp(14), dp(6))
        background = GradientDrawable().apply {
            cornerRadius = dp(8f)
            setColor(theme.genericActiveBackgroundColor)
        }
        setOnClickListener {
            InputFeedbacks.hapticFeedback(this)
            onDoneClick?.invoke()
        }
    }

    private val controlPanel = verticalLayout {
        gravity = gravityCenter
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = GradientDrawable().apply {
            cornerRadius = dp(12f)
            setColor(theme.popupBackgroundColor)
            setStroke(dp(1), theme.dividerColor)
        }
        elevation = dp(4f)
        add(scaleLabel, lParams(wrapContent, wrapContent) {
            bottomMargin = dp(6)
        })
        add(horizontalLayout {
            add(resetButton, lParams(wrapContent, wrapContent) {
                marginEnd = dp(8)
            })
            add(doneButton, lParams(wrapContent, wrapContent))
        }, lParams(wrapContent, wrapContent))
    }

    private val topLeftHandle = CornerBracketView(ctx, FloatingResizeCorner.TopLeft)
    private val topRightHandle = CornerBracketView(ctx, FloatingResizeCorner.TopRight)
    private val bottomLeftHandle = CornerBracketView(ctx, FloatingResizeCorner.BottomLeft)
    private val bottomRightHandle = CornerBracketView(ctx, FloatingResizeCorner.BottomRight)

    @SuppressLint("ClickableViewAccessibility")
    override val root = constraintLayout {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        visibility = View.GONE
        isClickable = true
        isFocusable = false
        background = GradientDrawable().apply {
            cornerRadius = dp(12f)
            setColor(theme.backgroundColor.alpha(0.55f))
            setStroke(dp(2), theme.genericActiveBackgroundColor)
        }

        val handleSize = dp(40)
        add(topLeftHandle, lParams(handleSize, handleSize) {
            topOfParent()
            leftOfParent()
        })
        add(topRightHandle, lParams(handleSize, handleSize) {
            topOfParent()
            rightOfParent()
        })
        add(bottomLeftHandle, lParams(handleSize, handleSize) {
            bottomOfParent()
            leftOfParent()
        })
        add(bottomRightHandle, lParams(handleSize, handleSize) {
            bottomOfParent()
            rightOfParent()
        })
        add(controlPanel, lParams(wrapContent, wrapContent) {
            centerInParent()
        })

        var downRawX = 0f
        var downRawY = 0f
        setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    InputFeedbacks.hapticFeedback(v)
                    onMoveStart?.invoke()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    onMoveBy?.invoke(event.rawX - downRawX, event.rawY - downRawY)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    onMoveEnd?.invoke(event.actionMasked == MotionEvent.ACTION_CANCEL)
                    true
                }
                else -> true
            }
        }
    }.also {
        setupCornerTouch(topLeftHandle, FloatingResizeCorner.TopLeft)
        setupCornerTouch(topRightHandle, FloatingResizeCorner.TopRight)
        setupCornerTouch(bottomLeftHandle, FloatingResizeCorner.BottomLeft)
        setupCornerTouch(bottomRightHandle, FloatingResizeCorner.BottomRight)
    }

    fun updateScaleText(percent: Int) {
        scaleLabel.text = "$percent%"
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupCornerTouch(handle: CornerBracketView, corner: FloatingResizeCorner) {
        var downRawX = 0f
        var downRawY = 0f
        handle.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    InputFeedbacks.hapticFeedback(v)
                    onResizeStart?.invoke(corner)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    onResizeBy?.invoke(corner, event.rawX - downRawX, event.rawY - downRawY)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    onResizeEnd?.invoke(event.actionMasked == MotionEvent.ACTION_CANCEL)
                    true
                }
                else -> true
            }
        }
    }

    @SuppressLint("ViewConstructor")
    private inner class CornerBracketView(
        context: Context,
        private val corner: FloatingResizeCorner
    ) : View(context) {
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(3.5f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = theme.genericActiveBackgroundColor
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = theme.genericActiveBackgroundColor
        }
        private val path = Path()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val pad = dp(6f)
            val arm = dp(16f)
            val dotRadius = dp(4f)
            path.reset()
            val cx: Float
            val cy: Float
            when (corner) {
                FloatingResizeCorner.TopLeft -> {
                    cx = pad
                    cy = pad
                    path.moveTo(pad, pad + arm)
                    path.lineTo(pad, pad)
                    path.lineTo(pad + arm, pad)
                }
                FloatingResizeCorner.TopRight -> {
                    cx = width - pad
                    cy = pad
                    path.moveTo(cx - arm, pad)
                    path.lineTo(cx, pad)
                    path.lineTo(cx, pad + arm)
                }
                FloatingResizeCorner.BottomLeft -> {
                    cx = pad
                    cy = height - pad
                    path.moveTo(pad, cy - arm)
                    path.lineTo(pad, cy)
                    path.lineTo(pad + arm, cy)
                }
                FloatingResizeCorner.BottomRight -> {
                    cx = width - pad
                    cy = height - pad
                    path.moveTo(cx - arm, cy)
                    path.lineTo(cx, cy)
                    path.lineTo(cx, cy - arm)
                }
            }
            canvas.drawPath(path, strokePaint)
            canvas.drawCircle(cx, cy, dotRadius, dotPaint)
        }
    }
}
