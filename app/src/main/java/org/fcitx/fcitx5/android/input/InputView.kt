/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2026 Fcitx5 for Android Contributors
 */

package org.fcitx.fcitx5.android.input

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Point
import android.graphics.Rect
import android.graphics.Region
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.ImageView
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.core.CapabilityFlags
import org.fcitx.fcitx5.android.core.FcitxEvent
import org.fcitx.fcitx5.android.daemon.FcitxConnection
import org.fcitx.fcitx5.android.daemon.launchOnReady
import org.fcitx.fcitx5.android.data.InputFeedbacks
import org.fcitx.fcitx5.android.data.prefs.AppPrefs
import org.fcitx.fcitx5.android.data.prefs.ManagedPreference
import org.fcitx.fcitx5.android.data.prefs.ManagedPreferenceProvider
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.data.theme.ThemeManager
import org.fcitx.fcitx5.android.input.bar.KawaiiBarComponent
import org.fcitx.fcitx5.android.input.broadcast.InputBroadcaster
import org.fcitx.fcitx5.android.input.broadcast.PreeditEmptyStateComponent
import org.fcitx.fcitx5.android.input.broadcast.PunctuationComponent
import org.fcitx.fcitx5.android.input.broadcast.ReturnKeyDrawableComponent
import org.fcitx.fcitx5.android.input.candidates.horizontal.HorizontalCandidateComponent
import org.fcitx.fcitx5.android.input.floating.FloatingBarUi
import org.fcitx.fcitx5.android.input.floating.FloatingResizeCorner
import org.fcitx.fcitx5.android.input.floating.FloatingResizeOverlayUi
import org.fcitx.fcitx5.android.input.keyboard.CommonKeyActionListener
import org.fcitx.fcitx5.android.input.keyboard.KeyboardHeightPercentBase.DisplayMetrics
import org.fcitx.fcitx5.android.input.keyboard.KeyboardHeightPercentBase.RealSize
import org.fcitx.fcitx5.android.input.keyboard.KeyboardWindow
import org.fcitx.fcitx5.android.input.picker.emojiPicker
import org.fcitx.fcitx5.android.input.picker.emoticonPicker
import org.fcitx.fcitx5.android.input.picker.symbolPicker
import org.fcitx.fcitx5.android.input.popup.PopupComponent
import org.fcitx.fcitx5.android.input.preedit.PreeditComponent
import org.fcitx.fcitx5.android.input.wm.InputWindowManager
import org.fcitx.fcitx5.android.utils.alpha
import org.fcitx.fcitx5.android.utils.unset
import org.fcitx.fcitx5.android.utils.windowManager
import org.mechdancer.dependency.DynamicScope
import org.mechdancer.dependency.manager.wrapToUniqueComponent
import org.mechdancer.dependency.plusAssign
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.above
import splitties.views.dsl.constraintlayout.below
import splitties.views.dsl.constraintlayout.bottomOfParent
import splitties.views.dsl.constraintlayout.centerHorizontally
import splitties.views.dsl.constraintlayout.centerVertically
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.endOfParent
import splitties.views.dsl.constraintlayout.endToStartOf
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.leftOfParent
import splitties.views.dsl.constraintlayout.parentId
import splitties.views.dsl.constraintlayout.startOfParent
import splitties.views.dsl.constraintlayout.startToEndOf
import splitties.views.dsl.constraintlayout.topOfParent
import splitties.views.dsl.core.add
import splitties.views.dsl.core.imageView
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.core.textView
import splitties.views.dsl.core.view
import splitties.views.dsl.core.wrapContent
import splitties.views.existingOrNewId
import splitties.views.gravityCenter
import splitties.views.imageDrawable
import timber.log.Timber
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@SuppressLint("ViewConstructor")
class InputView(
    service: FcitxInputMethodService,
    fcitx: FcitxConnection,
    theme: Theme
) : BaseInputView(service, fcitx, theme) {

    private val keyBorder by ThemeManager.prefs.keyBorder

    private val customBackground = imageView {
        scaleType = ImageView.ScaleType.CENTER_CROP
    }

    private val placeholderOnClickListener = OnClickListener { }

    // use clickable view as padding, so MotionEvent can be split to padding view and keyboard view
    private val leftPaddingSpace = view(::View) {
        setOnClickListener(placeholderOnClickListener)
    }
    private val rightPaddingSpace = view(::View) {
        setOnClickListener(placeholderOnClickListener)
    }
    private val bottomPaddingSpace = view(::View) {
        // height as keyboardBottomPadding
        // bottomMargin as WindowInsets (Navigation Bar) offset
        setOnClickListener(placeholderOnClickListener)
    }

    private val scope = DynamicScope()
    private val broadcaster = InputBroadcaster()
    private val popup = PopupComponent()
    private val punctuation = PunctuationComponent()
    private val returnKeyDrawable = ReturnKeyDrawableComponent()
    private val preeditEmptyState = PreeditEmptyStateComponent()
    private val preedit = PreeditComponent()
    private val commonKeyActionListener = CommonKeyActionListener()
    private val windowManager = InputWindowManager()
    private val kawaiiBar = KawaiiBarComponent()
    private val horizontalCandidate = HorizontalCandidateComponent()
    private val keyboardWindow = KeyboardWindow()
    private val symbolPicker = symbolPicker()
    private val emojiPicker = emojiPicker()
    private val emoticonPicker = emoticonPicker()

    private fun setupScope() {
        scope += this@InputView.wrapToUniqueComponent()
        scope += service.wrapToUniqueComponent()
        scope += fcitx.wrapToUniqueComponent()
        scope += theme.wrapToUniqueComponent()
        scope += themedContext.wrapToUniqueComponent()
        scope += broadcaster
        scope += popup
        scope += punctuation
        scope += returnKeyDrawable
        scope += preeditEmptyState
        scope += preedit
        scope += commonKeyActionListener
        scope += windowManager
        scope += kawaiiBar
        scope += horizontalCandidate
        broadcaster.onScopeSetupFinished(scope)
    }

    private val keyboardPrefs = AppPrefs.getInstance().keyboard
    private val internalPrefs = AppPrefs.getInstance().internal

    private val focusChangeResetKeyboard by keyboardPrefs.focusChangeResetKeyboard
    var isFloatingMode: Boolean = service.resolveFloatingMode()
        private set

    private val keyboardHeightPercent = keyboardPrefs.keyboardHeightPercent
    private val keyboardHeightPercentLandscape = keyboardPrefs.keyboardHeightPercentLandscape
    private val keyboardSidePadding = keyboardPrefs.keyboardSidePadding
    private val keyboardSidePaddingLandscape = keyboardPrefs.keyboardSidePaddingLandscape
    private val keyboardBottomPadding = keyboardPrefs.keyboardBottomPadding
    private val keyboardBottomPaddingLandscape = keyboardPrefs.keyboardBottomPaddingLandscape

    private val advancedPrefs = AppPrefs.getInstance().advanced
    private val keyboardHeightPercentBase = advancedPrefs.keyboardHeightPercentBase

    private val keyboardSizePrefs = listOf(
        keyboardHeightPercent,
        keyboardHeightPercentLandscape,
        keyboardSidePadding,
        keyboardSidePaddingLandscape,
        keyboardBottomPadding,
        keyboardBottomPaddingLandscape,
        keyboardHeightPercentBase,
    )

    private val keyboardHeightPx: Int
        get() {
            val baseType = keyboardHeightPercentBase.getValue()
            val base = when (baseType) {
                DisplayMetrics -> resources.displayMetrics.heightPixels
                RealSize -> Point().also {
                    @Suppress("DEPRECATION")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        context.display
                    } else {
                        context.windowManager.defaultDisplay
                    }.getRealSize(it)
                }.y
            }
            val percent = when (resources.configuration.orientation) {
                Configuration.ORIENTATION_LANDSCAPE -> keyboardHeightPercentLandscape
                else -> keyboardHeightPercent
            }.getValue()
            Timber.d("keyboardHeightPx get(): baseType=${baseType}, base=${base}, percent=${percent}")
            return base * percent / 100
        }

    private val keyboardSidePaddingPx: Int
        get() {
            val value = when (resources.configuration.orientation) {
                Configuration.ORIENTATION_LANDSCAPE -> keyboardSidePaddingLandscape
                else -> keyboardSidePadding
            }.getValue()
            return dp(value)
        }

    private val keyboardBottomPaddingPx: Int
        get() {
            val value = when (resources.configuration.orientation) {
                Configuration.ORIENTATION_LANDSCAPE -> keyboardBottomPaddingLandscape
                else -> keyboardBottomPadding
            }.getValue()
            return dp(value)
        }

    @Keep
    private val onKeyboardSizeChangeListener = ManagedPreferenceProvider.OnChangeListener { key ->
        if (keyboardSizePrefs.any { it.key == key }) {
            updateKeyboardSize()
        }
    }

    private val floatingBar = FloatingBarUi(themedContext, theme)
    private val resizeOverlay = FloatingResizeOverlayUi(themedContext, theme)

    private val dockTargetDrawable by lazy {
        GradientDrawable().apply {
            cornerRadius = dp(16f)
            setColor(theme.backgroundColor.alpha(0.75f))
            setStroke(dp(2), theme.genericActiveBackgroundColor)
        }
    }

    private val dockTargetHint = textView {
        text = themedContext.getString(R.string.release_to_dock)
        textSize = 13f
        gravity = gravityCenter
        setTextColor(theme.keyTextColor)
        background = dockTargetDrawable
        elevation = dp(10f)
        visibility = GONE
    }

    private val floatingCornerRadius by lazy { dp(12f) }
    private val floatingOutlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, floatingCornerRadius)
        }
    }
    private val preeditFloatingCornerRadius by lazy { dp(8f) }
    private val preeditOutlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, preeditFloatingCornerRadius)
        }
    }
    private val floatingBorderDrawable by lazy {
        GradientDrawable().apply {
            cornerRadius = floatingCornerRadius
            setColor(Color.TRANSPARENT)
            setStroke(dp(1), theme.dividerColor.alpha(0.6f))
        }
    }

    private val floatingChromeHeightPx: Int
        get() = dp(KawaiiBarComponent.HEIGHT + FloatingBarUi.HEIGHT)

    private var safeLeftInset = 0
    private var safeTopInset = 0
    private var safeRightInset = 0
    private var safeBottomInset = 0
    private var dockNavBarBottomInset = 0

    private var containerWidth = 0
    private var containerHeight = 0

    private var floatingCurrentX = 0
    private var floatingCurrentY = 0
    private var floatingBaseWidth = 0
    private var floatingBaseKeyboardHeight = 0
    private var floatingCurrentScale = 1f
    private var floatingPlacePreeditBelow = false
    private var floatingGeometryInitialized = false
    private var floatingUserInteracted = false

    private var dragStartX = 0
    private var dragStartY = 0
    private var dragStartVisualWidth = 0
    private var dragStartVisualHeight = 0
    private var dragStartScale = 1f
    private var shouldDockOnRelease = false

    private val tempRect = Rect()
    private val tempLoc = intArrayOf(0, 0)

    private val isLandscape: Boolean
        get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private val currentFloatingXPref: ManagedPreference.PFloat
        get() = if (isLandscape) internalPrefs.floatingXLandscape else internalPrefs.floatingX

    private val currentFloatingYPref: ManagedPreference.PFloat
        get() = if (isLandscape) internalPrefs.floatingYLandscape else internalPrefs.floatingY

    private val currentFloatingScalePref: ManagedPreference.PFloat
        get() = if (isLandscape) internalPrefs.floatingScaleLandscape else internalPrefs.floatingScale

    private fun dpToPx(value: Float): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun pxToDp(value: Int): Float = value / resources.displayMetrics.density

    private val preeditLayoutChangeListener =
        OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            if (isFloatingMode) {
                v.pivotX = 0f
                v.pivotY = if (floatingPlacePreeditBelow) 0f else v.height.toFloat()
            }
        }

    val keyboardView: View

    init {
        // MUST call before any operation
        setupScope()

        // restore punctuation mapping in case of InputView recreation
        fcitx.launchOnReady {
            punctuation.updatePunctuationMapping(it.statusAreaActionsCached)
        }

        // make sure KeyboardWindow's view has been created before it receives any broadcast
        windowManager.addEssentialWindow(keyboardWindow, createView = true)
        windowManager.addEssentialWindow(symbolPicker)
        windowManager.addEssentialWindow(emojiPicker)
        windowManager.addEssentialWindow(emoticonPicker)
        // show KeyboardWindow by default
        windowManager.attachWindow(KeyboardWindow)

        broadcaster.onImeUpdate(fcitx.runImmediately { inputMethodEntryCached })

        customBackground.imageDrawable = theme.backgroundDrawable(keyBorder)

        keyboardView = constraintLayout {
            // allow MotionEvent to be delivered to keyboard while pressing on padding views.
            // although it should be default for apps targeting Honeycomb (3.0, API 11) and higher,
            // but it's not the case on some devices ... just set it here
            isMotionEventSplittingEnabled = true
            add(customBackground, lParams {
                centerVertically()
                centerHorizontally()
            })
            add(kawaiiBar.view, lParams(matchParent, dp(KawaiiBarComponent.HEIGHT)) {
                topOfParent()
                centerHorizontally()
            })
            add(leftPaddingSpace, lParams {
                below(kawaiiBar.view)
                startOfParent()
                above(floatingBar.root)
            })
            add(rightPaddingSpace, lParams {
                below(kawaiiBar.view)
                endOfParent()
                above(floatingBar.root)
            })
            add(windowManager.view, lParams {
                below(kawaiiBar.view)
                above(floatingBar.root)
                /**
                 * set start and end constrain in [updateKeyboardSize]
                 */
            })
            add(floatingBar.root, lParams(matchParent, dp(FloatingBarUi.HEIGHT)) {
                above(bottomPaddingSpace)
                centerHorizontally()
            })
            add(bottomPaddingSpace, lParams {
                startToEndOf(leftPaddingSpace)
                endToStartOf(rightPaddingSpace)
                bottomOfParent()
            })
        }

        setupFloatingControls()
        preedit.ui.root.addOnLayoutChangeListener(preeditLayoutChangeListener)

        add(preedit.ui.root, lParams(matchParent, wrapContent) {
            above(keyboardView)
            centerHorizontally()
        })
        add(keyboardView, lParams(matchParent, wrapContent) {
            centerHorizontally()
            bottomOfParent()
        })
        add(dockTargetHint, lParams(matchParent, dp(48)) {
            bottomOfParent(dp(12))
            centerHorizontally()
            leftMargin = dp(16)
            rightMargin = dp(16)
        })
        add(resizeOverlay.root, lParams(wrapContent, wrapContent) {
            leftOfParent()
            topOfParent()
        })
        resizeOverlay.root.elevation = dp(12f)
        add(popup.root, lParams(matchParent, matchParent) {
            centerVertically()
            centerHorizontally()
        })
        popup.root.elevation = dp(14f)

        applyFloatingMode(dismissResizeOverlay = true)

        keyboardPrefs.registerOnChangeListener(onKeyboardSizeChangeListener)
        advancedPrefs.registerOnChangeListener(onKeyboardSizeChangeListener)
    }

    fun syncFloatingMode(floating: Boolean) {
        if (isFloatingMode == floating) return
        isFloatingMode = floating
        applyFloatingMode(dismissResizeOverlay = true)
    }

    private fun setupFloatingControls() {
        val startMove = {
            floatingUserInteracted = true
            dragStartX = floatingCurrentX
            dragStartY = floatingCurrentY
            shouldDockOnRelease = false
            updateFloatingCardBorder(active = true)
        }
        val moveBy = { dx: Float, dy: Float ->
            val (safeLeft, safeTop, safeRight, safeBottom) = getSafeBounds()
            val visualW = (floatingBaseWidth * floatingCurrentScale).roundToInt()
            val visualH = ((floatingBaseKeyboardHeight + floatingChromeHeightPx) * floatingCurrentScale).roundToInt()
            val maxX = (safeRight - visualW).coerceAtLeast(safeLeft)
            val maxY = (safeBottom - visualH).coerceAtLeast(safeTop)
            val newX = (dragStartX + dx).roundToInt().coerceIn(safeLeft, maxX)
            val rawNewY = (dragStartY + dy).roundToInt()
            val overDragY = rawNewY - maxY
            if (resizeOverlay.root.visibility != VISIBLE && overDragY > dp(16)) {
                val dockReady = overDragY > dp(32)
                if (dockReady != shouldDockOnRelease) {
                    shouldDockOnRelease = dockReady
                    if (dockReady) {
                        InputFeedbacks.hapticFeedback(floatingBar.root, longPress = true)
                    }
                }
                dockTargetHint.visibility = VISIBLE
                dockTargetHint.alpha = if (dockReady) 1f else 0.55f
            } else {
                shouldDockOnRelease = false
                dockTargetHint.visibility = GONE
            }
            val pullOffset = if (overDragY > 0 && resizeOverlay.root.visibility != VISIBLE) {
                min(overDragY / 3, dp(12))
            } else 0
            val newY = rawNewY.coerceIn(safeTop, maxY) + pullOffset
            applyFloatingFrame(
                newX,
                newY,
                floatingBaseWidth,
                floatingBaseKeyboardHeight,
                floatingCurrentScale,
                allowBottomPull = pullOffset > 0
            )
        }
        val endMove = { cancelled: Boolean ->
            dockTargetHint.visibility = GONE
            updateFloatingCardBorder(active = resizeOverlay.root.visibility == VISIBLE)
            if (!cancelled && shouldDockOnRelease) {
                shouldDockOnRelease = false
                service.setFloatingMode(false)
            } else {
                shouldDockOnRelease = false
                val (_, safeTop, _, safeBottom) = getSafeBounds()
                val visualH = ((floatingBaseKeyboardHeight + floatingChromeHeightPx) * floatingCurrentScale).roundToInt()
                val maxY = (safeBottom - visualH).coerceAtLeast(safeTop)
                if (floatingCurrentY > maxY) {
                    applyFloatingFrame(
                        floatingCurrentX,
                        maxY,
                        floatingBaseWidth,
                        floatingBaseKeyboardHeight,
                        floatingCurrentScale
                    )
                }
                saveFloatingPosition()
            }
        }
        val startResize = { _: FloatingResizeCorner ->
            floatingUserInteracted = true
            dragStartX = floatingCurrentX
            dragStartY = floatingCurrentY
            dragStartVisualWidth = (floatingBaseWidth * floatingCurrentScale).roundToInt()
            dragStartVisualHeight =
                ((floatingBaseKeyboardHeight + floatingChromeHeightPx) * floatingCurrentScale).roundToInt()
            dragStartScale = floatingCurrentScale
            updateFloatingCardBorder(active = true)
        }
        val resizeBy = { corner: FloatingResizeCorner, dx: Float, dy: Float ->
            val (safeLeft, safeTop, safeRight, safeBottom) = getSafeBounds()
            val safeW = (safeRight - safeLeft).coerceAtLeast(1)
            val safeH = (safeBottom - safeTop).coerceAtLeast(1)
            val baseW = floatingBaseWidth.toFloat()
            val baseTotalH = (floatingBaseKeyboardHeight + floatingChromeHeightPx).toFloat()

            val anchorX = when (corner) {
                FloatingResizeCorner.TopLeft, FloatingResizeCorner.BottomLeft ->
                    dragStartX + dragStartVisualWidth
                FloatingResizeCorner.TopRight, FloatingResizeCorner.BottomRight ->
                    dragStartX
            }
            val anchorY = when (corner) {
                FloatingResizeCorner.TopLeft, FloatingResizeCorner.TopRight ->
                    dragStartY + dragStartVisualHeight
                FloatingResizeCorner.BottomLeft, FloatingResizeCorner.BottomRight ->
                    dragStartY
            }

            val deltaScaleX = when (corner) {
                FloatingResizeCorner.TopLeft, FloatingResizeCorner.BottomLeft -> -dx / baseW
                FloatingResizeCorner.TopRight, FloatingResizeCorner.BottomRight -> dx / baseW
            }
            val deltaScaleY = when (corner) {
                FloatingResizeCorner.TopLeft, FloatingResizeCorner.TopRight -> -dy / baseTotalH
                FloatingResizeCorner.BottomLeft, FloatingResizeCorner.BottomRight -> dy / baseTotalH
            }
            val deltaScale = if (abs(deltaScaleX) >= abs(deltaScaleY)) deltaScaleX else deltaScaleY

            val screenMaxScale = min(MAX_FLOATING_SCALE, min(safeW / baseW, safeH / baseTotalH))
                .coerceAtLeast(MIN_FLOATING_SCALE)
            val newScale = (dragStartScale + deltaScale).coerceIn(MIN_FLOATING_SCALE, screenMaxScale)

            val newVisualW = (baseW * newScale).roundToInt()
            val newVisualH = (baseTotalH * newScale).roundToInt()
            val idealX = when (corner) {
                FloatingResizeCorner.TopLeft, FloatingResizeCorner.BottomLeft -> anchorX - newVisualW
                FloatingResizeCorner.TopRight, FloatingResizeCorner.BottomRight -> anchorX
            }
            val idealY = when (corner) {
                FloatingResizeCorner.TopLeft, FloatingResizeCorner.TopRight -> anchorY - newVisualH
                FloatingResizeCorner.BottomLeft, FloatingResizeCorner.BottomRight -> anchorY
            }
            val maxX = (safeRight - newVisualW).coerceAtLeast(safeLeft)
            val maxY = (safeBottom - newVisualH).coerceAtLeast(safeTop)
            val newX = idealX.coerceIn(safeLeft, maxX)
            val newY = idealY.coerceIn(safeTop, maxY)

            applyFloatingFrame(
                newX,
                newY,
                floatingBaseWidth,
                floatingBaseKeyboardHeight,
                newScale
            )
        }
        val endResize = { _: Boolean ->
            updateFloatingCardBorder(active = resizeOverlay.root.visibility == VISIBLE)
            saveFloatingGeometry()
        }

        floatingBar.apply {
            onDockClick = {
                service.setFloatingMode(false)
            }
            onToggleResizeOverlay = {
                setResizeOverlayVisible(resizeOverlay.root.visibility != VISIBLE)
            }
            onMoveStart = startMove
            onMoveBy = moveBy
            onMoveEnd = endMove
        }

        resizeOverlay.apply {
            onMoveStart = startMove
            onMoveBy = moveBy
            onMoveEnd = endMove
            onResizeStart = startResize
            onResizeBy = resizeBy
            onResizeEnd = endResize
            onResetClick = {
                resetFloatingGeometry()
            }
            onDoneClick = {
                setResizeOverlayVisible(false)
            }
        }
    }

    private fun setResizeOverlayVisible(visible: Boolean) {
        if (!isFloatingMode && visible) return
        resizeOverlay.root.visibility = if (visible) VISIBLE else GONE
        floatingBar.setResizeModeActive(visible)
        updateFloatingCardBorder(active = visible)
        if (visible) {
            updateResizeOverlayBounds()
        }
        requestLayout()
    }

    private fun updateResizeOverlayBounds() {
        if (resizeOverlay.root.visibility != VISIBLE) return
        val visualW = (floatingBaseWidth * floatingCurrentScale).roundToInt()
        val visualH = ((floatingBaseKeyboardHeight + floatingChromeHeightPx) * floatingCurrentScale).roundToInt()
        resizeOverlay.root.updateLayoutParams<LayoutParams> {
            width = visualW
            height = visualH
            leftMargin = floatingCurrentX
            topMargin = floatingCurrentY
        }
        resizeOverlay.updateScaleText((floatingCurrentScale * 100).roundToInt())
    }

    fun dismissResizeOverlay() {
        dockTargetHint.visibility = GONE
        shouldDockOnRelease = false
        if (resizeOverlay.root.visibility == VISIBLE) {
            setResizeOverlayVisible(false)
        }
    }

    private fun updateFloatingCardBorder(active: Boolean) {
        if (!isFloatingMode) return
        floatingBorderDrawable.setStroke(
            dp(if (active) 2 else 1),
            if (active) theme.genericActiveBackgroundColor else theme.dividerColor.alpha(0.6f)
        )
        keyboardView.invalidate()
    }

    private fun getSafeBounds(): IntArray {
        val w = if (containerWidth > 0) containerWidth else resources.displayMetrics.widthPixels
        val h = if (containerHeight > 0) containerHeight else resources.displayMetrics.heightPixels
        val left = safeLeftInset
        val top = safeTopInset
        val right = (w - safeRightInset).coerceAtLeast(left + 1)
        val bottom = (h - safeBottomInset).coerceAtLeast(top + 1)
        return intArrayOf(left, top, right, bottom)
    }

    private data class FloatingGeometry(
        val x: Int,
        val y: Int,
        val baseWidth: Int,
        val baseKeyboardHeight: Int,
        val scale: Float
    )

    private fun resolveClampedFloatingGeometry(useSavedPosition: Boolean = !floatingGeometryInitialized): FloatingGeometry {
        val (safeLeft, safeTop, safeRight, safeBottom) = getSafeBounds()
        val safeW = (safeRight - safeLeft).coerceAtLeast(1)
        val safeH = (safeBottom - safeTop).coerceAtLeast(1)

        val baseW = min(safeW, dp(380)).coerceAtLeast(min(safeW, dp(260)))
        val baseKeyboardH = (baseW * 0.62f).roundToInt()
        val baseTotalH = baseKeyboardH + floatingChromeHeightPx

        val maxScale = min(MAX_FLOATING_SCALE, min(safeW.toFloat() / baseW, safeH.toFloat() / baseTotalH))
            .coerceAtLeast(MIN_FLOATING_SCALE)
        val rawScale = if (useSavedPosition) currentFloatingScalePref.getValue() else floatingCurrentScale
        val scale = rawScale.coerceIn(MIN_FLOATING_SCALE, maxScale)

        val visualW = (baseW * scale).roundToInt()
        val visualH = (baseTotalH * scale).roundToInt()

        val savedX = currentFloatingXPref.getValue()
        val savedY = currentFloatingYPref.getValue()

        val maxX = (safeRight - visualW).coerceAtLeast(safeLeft)
        val maxY = (safeBottom - visualH).coerceAtLeast(safeTop)

        val useCurrentPos = floatingGeometryInitialized && (floatingUserInteracted || savedX >= 0f)
        val targetX = if (useCurrentPos) {
            floatingCurrentX.coerceIn(safeLeft, maxX)
        } else if (savedX < 0f) {
            safeLeft + (safeW - visualW) / 2
        } else {
            dpToPx(savedX).coerceIn(safeLeft, maxX)
        }
        val useCurrentY = floatingGeometryInitialized && (floatingUserInteracted || savedY >= 0f)
        val targetY = if (useCurrentY) {
            floatingCurrentY.coerceIn(safeTop, maxY)
        } else if (savedY < 0f) {
            (safeBottom - visualH - dp(24)).coerceIn(safeTop, maxY)
        } else {
            dpToPx(savedY).coerceIn(safeTop, maxY)
        }

        if (containerWidth > 0 && containerHeight > 0) {
            floatingGeometryInitialized = true
        }

        return FloatingGeometry(targetX, targetY, baseW, baseKeyboardH, scale)
    }

    private fun applyFloatingFrame(
        x: Int,
        y: Int,
        baseWidth: Int,
        baseKeyboardHeight: Int,
        scale: Float,
        allowBottomPull: Boolean = false
    ) {
        val (safeLeft, safeTop, safeRight, safeBottom) = getSafeBounds()
        val visualW = (baseWidth * scale).roundToInt()
        val visualH = ((baseKeyboardHeight + floatingChromeHeightPx) * scale).roundToInt()
        val maxX = (safeRight - visualW).coerceAtLeast(safeLeft)
        val maxY = (safeBottom - visualH).coerceAtLeast(safeTop)
        val clampedX = x.coerceIn(safeLeft, maxX)
        val clampedY = if (allowBottomPull) y.coerceAtLeast(safeTop) else y.coerceIn(safeTop, maxY)

        floatingCurrentX = clampedX
        floatingCurrentY = clampedY
        floatingBaseWidth = baseWidth
        floatingBaseKeyboardHeight = baseKeyboardHeight
        floatingCurrentScale = scale

        keyboardView.pivotX = 0f
        keyboardView.pivotY = 0f
        keyboardView.scaleX = scale
        keyboardView.scaleY = scale
        popup.popupScale = scale

        val kbParams = keyboardView.layoutParams as LayoutParams
        if (kbParams.width != baseWidth ||
            kbParams.leftMargin != clampedX ||
            kbParams.topMargin != clampedY ||
            kbParams.leftToLeft != LayoutParams.PARENT_ID ||
            kbParams.topToTop != LayoutParams.PARENT_ID ||
            kbParams.bottomToBottom != LayoutParams.UNSET
        ) {
            keyboardView.updateLayoutParams<LayoutParams> {
                this.width = baseWidth
                this.height = wrapContent
                startToStart = unset
                endToEnd = unset
                bottomToBottom = unset
                leftToLeft = parentId
                topToTop = parentId
                leftMargin = clampedX
                topMargin = clampedY
            }
        }
        if (windowManager.view.layoutParams.height != baseKeyboardHeight) {
            windowManager.view.updateLayoutParams {
                height = baseKeyboardHeight
            }
        }
        updateFloatingPreeditPosition()
        updateResizeOverlayBounds()
    }

    private fun updateFloatingPreeditPosition() {
        val kbId = keyboardView.existingOrNewId
        val visualH = ((floatingBaseKeyboardHeight + floatingChromeHeightPx) * floatingCurrentScale).roundToInt()
        val preeditVisualH = max(dp(48), (preedit.ui.root.height * floatingCurrentScale).roundToInt())
        val placeBelow = floatingCurrentY - safeTopInset < preeditVisualH + dp(4)
        floatingPlacePreeditBelow = placeBelow
        val desiredTopMargin = if (placeBelow) floatingCurrentY + visualH + dp(4) else 0
        val desiredBottomMargin = if (placeBelow) 0 else dp(4)

        preedit.ui.root.pivotX = 0f
        preedit.ui.root.pivotY = if (placeBelow) 0f else preedit.ui.root.height.toFloat()
        preedit.ui.root.scaleX = floatingCurrentScale
        preedit.ui.root.scaleY = floatingCurrentScale

        val p = preedit.ui.root.layoutParams as LayoutParams
        val needsUpdate = p.width != floatingBaseWidth ||
            p.leftToLeft != kbId ||
            p.topMargin != desiredTopMargin ||
            p.bottomMargin != desiredBottomMargin ||
            if (placeBelow) {
                p.topToTop != LayoutParams.PARENT_ID || p.bottomToTop != LayoutParams.UNSET
            } else {
                p.bottomToTop != kbId || p.topToTop != LayoutParams.UNSET
            }
        if (needsUpdate) {
            preedit.ui.root.updateLayoutParams<LayoutParams> {
                width = floatingBaseWidth
                startToStart = unset
                endToEnd = unset
                rightToRight = LayoutParams.UNSET
                topToBottom = LayoutParams.UNSET
                leftToLeft = kbId
                if (placeBelow) {
                    bottomToTop = unset
                    topToTop = parentId
                    bottomMargin = 0
                    topMargin = desiredTopMargin
                } else {
                    topToTop = unset
                    bottomToTop = kbId
                    topMargin = 0
                    bottomMargin = desiredBottomMargin
                }
            }
        }
    }

    private fun saveFloatingPosition() {
        currentFloatingXPref.setValue(pxToDp(floatingCurrentX))
        currentFloatingYPref.setValue(pxToDp(floatingCurrentY))
    }

    private fun saveFloatingGeometry() {
        saveFloatingPosition()
        currentFloatingScalePref.setValue(floatingCurrentScale)
    }

    private fun resetFloatingGeometry() {
        currentFloatingXPref.setValue(-1f)
        currentFloatingYPref.setValue(-1f)
        currentFloatingScalePref.setValue(currentFloatingScalePref.defaultValue)
        floatingGeometryInitialized = false
        floatingUserInteracted = false
        val g = resolveClampedFloatingGeometry(useSavedPosition = true)
        applyFloatingFrame(g.x, g.y, g.baseWidth, g.baseKeyboardHeight, g.scale)
    }

    private fun applyFloatingMode(dismissResizeOverlay: Boolean) {
        if (dismissResizeOverlay) {
            setResizeOverlayVisible(false)
        }
        dockTargetHint.visibility = GONE
        shouldDockOnRelease = false
        val floating = isFloatingMode
        broadcaster.onFloatingModeUpdate(floating)
        if (floating) {
            floatingGeometryInitialized = false
            floatingUserInteracted = false
            floatingBar.root.visibility = VISIBLE
            keyboardView.outlineProvider = floatingOutlineProvider
            keyboardView.clipToOutline = true
            keyboardView.elevation = dp(8f)
            keyboardView.foreground = floatingBorderDrawable
            updateFloatingCardBorder(active = resizeOverlay.root.visibility == VISIBLE)
            preedit.ui.root.elevation = dp(8f)
            preedit.ui.root.outlineProvider = preeditOutlineProvider
            preedit.ui.root.clipToOutline = true
        } else {
            floatingBar.root.visibility = GONE
            keyboardView.scaleX = 1f
            keyboardView.scaleY = 1f
            keyboardView.pivotX = 0f
            keyboardView.pivotY = 0f
            keyboardView.outlineProvider = ViewOutlineProvider.BACKGROUND
            keyboardView.clipToOutline = false
            keyboardView.elevation = 0f
            keyboardView.foreground = null
            popup.popupScale = 1f
            preedit.ui.root.scaleX = 1f
            preedit.ui.root.scaleY = 1f
            preedit.ui.root.pivotX = 0f
            preedit.ui.root.pivotY = 0f
            preedit.ui.root.elevation = 0f
            preedit.ui.root.outlineProvider = ViewOutlineProvider.BACKGROUND
            preedit.ui.root.clipToOutline = false
            keyboardView.updateLayoutParams<LayoutParams> {
                width = matchParent
                height = wrapContent
                leftToLeft = unset
                topToTop = unset
                leftMargin = 0
                topMargin = 0
                centerHorizontally()
                bottomOfParent()
            }
            preedit.ui.root.updateLayoutParams<LayoutParams> {
                width = matchParent
                height = wrapContent
                leftToLeft = unset
                rightToRight = LayoutParams.UNSET
                topToTop = LayoutParams.UNSET
                topToBottom = LayoutParams.UNSET
                topMargin = 0
                bottomMargin = 0
                above(keyboardView)
                centerHorizontally()
            }
        }
        updateKeyboardSize()
        requestApplyInsets()
        requestLayout()
    }

    private fun updateKeyboardSize() {
        if (isFloatingMode) {
            leftPaddingSpace.visibility = GONE
            rightPaddingSpace.visibility = GONE
            bottomPaddingSpace.updateLayoutParams<LayoutParams> {
                height = 0
                bottomMargin = 0
            }
            windowManager.view.updateLayoutParams<LayoutParams> {
                startToEnd = unset
                endToStart = unset
                startOfParent()
                endOfParent()
            }
            preedit.ui.root.setPadding(0, 0, 0, 0)
            kawaiiBar.view.setPadding(0, 0, 0, 0)
            val g = resolveClampedFloatingGeometry()
            applyFloatingFrame(g.x, g.y, g.baseWidth, g.baseKeyboardHeight, g.scale)
            return
        }
        windowManager.view.updateLayoutParams {
            height = keyboardHeightPx
        }
        bottomPaddingSpace.updateLayoutParams<LayoutParams> {
            height = keyboardBottomPaddingPx
            bottomMargin = dockNavBarBottomInset
        }
        val sidePadding = keyboardSidePaddingPx
        if (sidePadding == 0) {
            // hide side padding space views when unnecessary
            leftPaddingSpace.visibility = GONE
            rightPaddingSpace.visibility = GONE
            windowManager.view.updateLayoutParams<LayoutParams> {
                startToEnd = unset
                endToStart = unset
                startOfParent()
                endOfParent()
            }
        } else {
            leftPaddingSpace.visibility = VISIBLE
            rightPaddingSpace.visibility = VISIBLE
            leftPaddingSpace.updateLayoutParams {
                width = sidePadding
            }
            rightPaddingSpace.updateLayoutParams {
                width = sidePadding
            }
            windowManager.view.updateLayoutParams<LayoutParams> {
                startToStart = unset
                endToEnd = unset
                startToEndOf(leftPaddingSpace)
                endToStartOf(rightPaddingSpace)
            }
        }
        preedit.ui.root.setPadding(sidePadding, 0, sidePadding, 0)
        kawaiiBar.view.setPadding(sidePadding, 0, sidePadding, 0)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        if (w > 0 && h > 0 && (w != containerWidth || h != containerHeight)) {
            containerWidth = w
            containerHeight = h
            if (isFloatingMode) {
                val g = resolveClampedFloatingGeometry()
                applyFloatingFrame(g.x, g.y, g.baseWidth, g.baseKeyboardHeight, g.scale)
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun getFloatingTouchableRegion(region: Region) {
        region.setEmpty()
        if (keyboardView.width > 0 && keyboardView.height > 0) {
            keyboardView.getLocationInWindow(tempLoc)
            val visualW = (keyboardView.width * keyboardView.scaleX).roundToInt()
            val visualH = (keyboardView.height * keyboardView.scaleY).roundToInt()
            tempRect.set(
                tempLoc[0],
                tempLoc[1],
                tempLoc[0] + visualW,
                tempLoc[1] + visualH
            )
            region.set(tempRect)
        } else if (floatingBaseWidth > 0) {
            val visualW = (floatingBaseWidth * floatingCurrentScale).roundToInt()
            val visualH =
                ((floatingBaseKeyboardHeight + floatingChromeHeightPx) * floatingCurrentScale).roundToInt()
            tempRect.set(
                floatingCurrentX,
                floatingCurrentY,
                floatingCurrentX + visualW,
                floatingCurrentY + visualH
            )
            region.set(tempRect)
        }
        if (preedit.ui.root.visibility == VISIBLE && preedit.ui.root.width > 0 && preedit.ui.root.height > 0) {
            preedit.ui.root.getLocationInWindow(tempLoc)
            val preeditW = (preedit.ui.root.width * preedit.ui.root.scaleX).roundToInt()
            val preeditH = (preedit.ui.root.height * preedit.ui.root.scaleY).roundToInt()
            tempRect.set(
                tempLoc[0],
                tempLoc[1],
                tempLoc[0] + preeditW,
                tempLoc[1] + preeditH
            )
            region.union(tempRect)
        }
        if (resizeOverlay.root.visibility == VISIBLE && resizeOverlay.root.width > 0 && resizeOverlay.root.height > 0) {
            resizeOverlay.root.getLocationInWindow(tempLoc)
            tempRect.set(
                tempLoc[0],
                tempLoc[1],
                tempLoc[0] + resizeOverlay.root.width,
                tempLoc[1] + resizeOverlay.root.height
            )
            region.union(tempRect)
        }
        if (dockTargetHint.visibility == VISIBLE && dockTargetHint.width > 0 && dockTargetHint.height > 0) {
            dockTargetHint.getLocationInWindow(tempLoc)
            tempRect.set(
                tempLoc[0],
                tempLoc[1],
                tempLoc[0] + dockTargetHint.width,
                tempLoc[1] + dockTargetHint.height
            )
            region.union(tempRect)
        }
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val compat = WindowInsetsCompat.toWindowInsetsCompat(insets)
        val safe = compat.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        safeLeftInset = safe.left
        safeTopInset = safe.top
        safeRightInset = safe.right
        dockNavBarBottomInset = if (ignoreSystemWindowInsets) 0 else getNavBarBottomInset(insets)
        safeBottomInset = max(safe.bottom, getNavBarBottomInset(insets, ignorePref = isFloatingMode))
        dockTargetHint.updateLayoutParams<LayoutParams> {
            bottomMargin = safeBottomInset + dp(12)
        }
        if (isFloatingMode) {
            bottomPaddingSpace.updateLayoutParams<LayoutParams> {
                bottomMargin = 0
            }
            val g = resolveClampedFloatingGeometry()
            applyFloatingFrame(g.x, g.y, g.baseWidth, g.baseKeyboardHeight, g.scale)
        } else {
            bottomPaddingSpace.updateLayoutParams<LayoutParams> {
                bottomMargin = dockNavBarBottomInset
            }
        }
        return insets
    }

    /**
     * called when [InputView] is about to show, or restart
     */
    fun startInput(info: EditorInfo, capFlags: CapabilityFlags, restarting: Boolean = false) {
        dismissResizeOverlay()
        broadcaster.onStartInput(info, capFlags)
        returnKeyDrawable.updateDrawableOnEditorInfo(info)
        if (focusChangeResetKeyboard || !restarting) {
            windowManager.attachWindow(KeyboardWindow)
        }
    }

    override fun onStartHandleFcitxEvent() {
        val inputPanelData = fcitx.runImmediately { inputPanelCached }
        val inputMethodEntry = fcitx.runImmediately { inputMethodEntryCached }
        val statusAreaActions = fcitx.runImmediately { statusAreaActionsCached }
        arrayOf(
            FcitxEvent.InputPanelEvent(inputPanelData),
            FcitxEvent.IMChangeEvent(inputMethodEntry),
            FcitxEvent.StatusAreaEvent(
                FcitxEvent.StatusAreaEvent.Data(statusAreaActions, inputMethodEntry)
            )
        ).forEach { handleFcitxEvent(it) }
    }

    override fun handleFcitxEvent(it: FcitxEvent<*>) {
        when (it) {
            is FcitxEvent.CandidateListEvent -> {
                broadcaster.onCandidateUpdate(it.data)
            }
            is FcitxEvent.ClientPreeditEvent -> {
                preeditEmptyState.updatePreeditEmptyState(clientPreedit = it.data)
                broadcaster.onClientPreeditUpdate(it.data)
            }
            is FcitxEvent.InputPanelEvent -> {
                preeditEmptyState.updatePreeditEmptyState(preedit = it.data.preedit)
                broadcaster.onInputPanelUpdate(it.data)
            }
            is FcitxEvent.IMChangeEvent -> {
                broadcaster.onImeUpdate(it.data)
            }
            is FcitxEvent.StatusAreaEvent -> {
                punctuation.updatePunctuationMapping(it.data.actions)
                broadcaster.onStatusAreaUpdate(it.data.actions)
            }
            else -> {}
        }
    }

    fun updateSelection(start: Int, end: Int) {
        broadcaster.onSelectionUpdate(start, end)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun handleInlineSuggestions(response: InlineSuggestionsResponse): Boolean {
        return kawaiiBar.handleInlineSuggestions(response)
    }

    override fun onDetachedFromWindow() {
        dismissResizeOverlay()
        preedit.ui.root.removeOnLayoutChangeListener(preeditLayoutChangeListener)
        advancedPrefs.unregisterOnChangeListener(onKeyboardSizeChangeListener)
        keyboardPrefs.unregisterOnChangeListener(onKeyboardSizeChangeListener)
        // clear DynamicScope, implies that InputView should not be attached again after detached.
        scope.clear()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val MIN_FLOATING_SCALE = 0.55f
        private const val MAX_FLOATING_SCALE = 1.15f
    }

}
