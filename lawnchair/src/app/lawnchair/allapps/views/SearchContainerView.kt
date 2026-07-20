package app.lawnchair.allapps.views

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.util.AttributeSet
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import app.lawnchair.allapps.LawnchairAlphabeticalAppsList
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.search.LawnchairSearchUiDelegate
import app.lawnchair.theme.color.tokens.ColorTokens
import com.android.launcher3.allapps.LauncherAllAppsContainerView
import com.patrykmichalik.opto.core.firstBlocking

/**
 * nova fork: the app-drawer container. When category-tabs mode is on it hosts a Nova-style
 * horizontal category tab strip at the top of the drawer; tapping a tab filters the list to
 * that category (see [LawnchairAlphabeticalAppsList]). Swipe-to-switch is layered on separately.
 */
class SearchContainerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LauncherAllAppsContainerView(context, attrs, defStyleAttr) {

    override fun createSearchUiDelegate() = LawnchairSearchUiDelegate(this)

    private var tabStrip: HorizontalScrollView? = null
    private var tabRow: LinearLayout? = null
    private var lastInsets: Rect = Rect()

    private val lawnchairList: LawnchairAlphabeticalAppsList<*>?
        get() = personalAppList as? LawnchairAlphabeticalAppsList<*>

    // nova fork: horizontal fling on the drawer switches category (looping). A non-stealing
    // detector so vertical scrolling and icon taps are unaffected.
    private val swipeDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float,
            ): Boolean {
                val list = lawnchairList ?: return false
                if (!list.categoryTabsActive || list.categoryTitles.size <= 1) return false
                val threshold = PreferenceManager2.getInstance(context)
                    .drawerCategorySwipeThreshold.firstBlocking().toFloat()
                if (abs(velocityX) <= abs(velocityY) || abs(velocityX) < threshold) return false
                val direction = if (velocityX < 0) 1 else -1 // swipe left -> next category
                switchCategory(list.currentCategoryIndex + direction)
                return true
            }
        },
    )

    private fun switchCategory(index: Int) {
        val list = lawnchairList ?: return
        list.setCurrentCategory(index)
        activeRecyclerView?.scrollToPosition(0)
        rebuildTabs()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // Observe the full touch stream (DOWN..UP) so the fling detector works even when the
        // RecyclerView or an app icon consumes the gesture. Pure observation — we never steal it.
        if (lawnchairList?.categoryTabsActive == true) {
            swipeDetector.onTouchEvent(ev)
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        val list = lawnchairList ?: return
        if (!list.categoryTabsActive) return
        buildTabStrip()
        list.onCategoriesChanged = { rebuildTabs() }
    }

    private fun buildTabStrip() {
        if (tabStrip != null) return
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
            // Opaque background so the scrolling app list passes cleanly under the strip.
            setBackgroundColor(ColorTokens.SurfaceDimColor.resolveColor(context))
            addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        val lp = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        lp.addRule(ALIGN_PARENT_TOP)
        addView(scroll, lp)
        tabStrip = scroll
        tabRow = row
        rebuildTabs()
    }

    private fun rebuildTabs() {
        val list = lawnchairList ?: return
        val row = tabRow ?: return
        val strip = tabStrip ?: return
        val titles = list.categoryTitles
        row.removeAllViews()
        titles.forEachIndexed { index, title ->
            val tab = TextView(context).apply {
                text = title
                setPadding(dp(16), dp(12), dp(16), dp(12))
                setTextColor(if (index == list.currentCategoryIndex) Color.WHITE else Color.GRAY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                isAllCaps = true
                setOnClickListener { switchCategory(index) }
            }
            row.addView(tab)
        }
        strip.visibility = if (titles.size > 1) View.VISIBLE else View.GONE
        applyListInset()
    }

    override fun setInsets(insets: Rect) {
        super.setInsets(insets)
        lastInsets = Rect(insets)
        val strip = tabStrip ?: return
        // The container top padding is capped in setPadding() when category mode is on, so the
        // strip is anchored right below the status bar; no extra top margin is needed.
        (strip.layoutParams as LayoutParams).topMargin = 0
        // Re-apply the capped padding now that the real status-bar inset is known (setPadding may
        // have run first with a stale 0 inset, which would tuck the strip under the status bar).
        if (lawnchairList?.categoryTabsActive == true) {
            super.setPadding(paddingLeft, insets.top + dp(8), paddingRight, paddingBottom)
        }
        strip.requestLayout()
        applyListInset()
    }

    override fun setPadding(left: Int, top: Int, right: Int, bottom: Int) {
        // nova fork: in category-tabs mode the drawer's large top padding (empty sheet space) is
        // wasted — cap it to just clear the status bar so the tab strip sits near the top.
        val cappedTop = if (lawnchairList?.categoryTabsActive == true) {
            lastInsets.top + dp(8)
        } else {
            top
        }
        super.setPadding(left, cappedTop, right, bottom)
    }

    /**
     * Push the app list down so the first row clears the floating tab strip. The RecyclerView
     * already sits inside the container's top padding, so we only add the strip's own height
     * (the strip is anchored at that same padding edge).
     */
    private fun applyListInset() {
        val strip = tabStrip ?: return
        if (strip.visibility != View.VISIBLE) return
        strip.post {
            val rv = activeRecyclerView ?: return@post
            val top = strip.height
            if (rv.paddingTop != top) {
                rv.setPadding(rv.paddingLeft, top, rv.paddingRight, rv.paddingBottom)
            }
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
