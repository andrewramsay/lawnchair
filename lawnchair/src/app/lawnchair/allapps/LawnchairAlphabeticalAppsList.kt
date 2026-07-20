package app.lawnchair.allapps

import android.content.Context
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import app.lawnchair.data.folder.FolderEntry
import app.lawnchair.data.folder.model.FolderOrderUtils
import app.lawnchair.data.folder.model.FolderViewModel
import app.lawnchair.launcher
import app.lawnchair.preferences.PreferenceManager
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.util.categorizeAppsWithSystemAndGoogle
import app.lawnchair.util.observeOnce
import com.android.launcher3.InvariantDeviceProfile.OnIDPChangeListener
import com.android.launcher3.allapps.AllAppsStore
import com.android.launcher3.allapps.AlphabeticalAppsList
import com.android.launcher3.allapps.BaseAllAppsAdapter.AdapterItem
import com.android.launcher3.allapps.PrivateProfileManager
import com.android.launcher3.allapps.WorkProfileManager
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.views.ActivityContext
import com.patrykmichalik.opto.core.firstBlocking
import com.patrykmichalik.opto.core.onEach
import java.util.function.Predicate

@Suppress("SYNTHETIC_PROPERTY_WITHOUT_JAVA_ORIGIN")
class LawnchairAlphabeticalAppsList<T>(
    private val context: T,
    private val appsStore: AllAppsStore<T>,
    workProfileManager: WorkProfileManager?,
    privateProfileManager: PrivateProfileManager?,
) : AlphabeticalAppsList<T>(context, appsStore, workProfileManager, privateProfileManager),
    OnIDPChangeListener,
    DefaultLifecycleObserver
    where T : Context, T : ActivityContext {

    private var hiddenApps: Set<String> = setOf()
    private val prefs2 = PreferenceManager2.getInstance(context)
    private val prefs = PreferenceManager.getInstance(context)

    private val viewModel = FolderViewModel(
        (context as? ComponentActivity)?.application ?: context.launcher.application,
    )
    private var folderList = mutableListOf<FolderEntry>()
    private val filteredList = mutableListOf<AppInfo>()

    // nova fork: category-tabs mode. currentCategoryIndex 0 = default "Apps" (uncategorized),
    // 1..N map to folderList[index-1]. categoryTitles drives the drawer tab strip.
    private var categoryTabsEnabled = prefs2.drawerCategoryTabs.firstBlocking()
    var currentCategoryIndex = 0
        private set

    val categoryTitles: List<String>
        get() = if (categoryTabsEnabled) {
            listOf(context.getString(com.android.launcher3.R.string.all_apps_button_label)) +
                folderList.map { it.title }
        } else {
            emptyList()
        }

    val categoryTabsActive: Boolean get() = categoryTabsEnabled

    /** Invoked when the set of categories (or the mode) changes, so the tab strip can rebuild. */
    var onCategoriesChanged: (() -> Unit)? = null

    /** Switch the visible category. Wraps around (looping) and rebuilds the list. */
    fun setCurrentCategory(index: Int) {
        val count = categoryTitles.size
        if (count == 0) return
        val wrapped = ((index % count) + count) % count
        if (wrapped != currentCategoryIndex) {
            currentCategoryIndex = wrapped
            onAppsUpdated()
        }
    }

    private val folderOrder get() = FolderOrderUtils.stringToIntList(prefs.drawerListOrder.get())

    init {
        context.launcher.deviceProfile.inv.addOnChangeListener(this)
        (context as? LifecycleOwner)?.lifecycle?.addObserver(this)
        try {
            prefs2.hiddenApps.onEach(launchIn = context.launcher.lifecycleScope) {
                hiddenApps = it
                onAppsUpdated()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to initialize hidden apps", t)
        }
        prefs2.drawerCategoryTabs.onEach(launchIn = context.launcher.lifecycleScope) {
            categoryTabsEnabled = it
            currentCategoryIndex = 0
            onCategoriesChanged?.invoke()
            onAppsUpdated()
        }
        observeFolders()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        context.launcher.deviceProfile.inv.removeOnChangeListener(this)
    }

    private fun observeFolders() {
        viewModel.folders.observeOnce(context as LifecycleOwner) { folders ->
            if (folders != null) {
                folderList = folders
                    .sortedBy {
                        val index = folderOrder.indexOf(it.id)
                        if (index == -1) Int.MAX_VALUE else index
                    }
                    .toMutableList()
                if (currentCategoryIndex >= folderList.size + 1) currentCategoryIndex = 0
                onCategoriesChanged?.invoke()
                updateAdapterItems()
            }
        }
    }

    override fun updateItemFilter(itemFilter: Predicate<ItemInfo>?) {
        mItemFilter = Predicate { info ->
            require(info is AppInfo) { "`info` must be an instance of `AppInfo`." }
            val componentKey = info.toComponentKey().toString()
            (itemFilter?.test(info) != false) && !hiddenApps.contains(componentKey)
        }
        onAppsUpdated()
    }

    override fun addAppsWithSections(appList: List<AppInfo?>?, startPosition: Int): Int {
        if (appList.isNullOrEmpty()) return startPosition
        val drawerListDefault = prefs.drawerList.get()
        filteredList.clear()
        var position = startPosition

        // Show app drawer folders only on main profile, to prevent state complexity
        if (isWorkOrPrivateSpace(appList)) return super.addAppsWithSections(appList, position)

        // nova fork: category-tabs mode — show only the current category's apps (flat, A-Z
        // sectioned, no inline folders). Default tab (index 0) shows uncategorized apps.
        if (categoryTabsEnabled) {
            val categorized = folderList.flatMap { it.itemComponentKeys }.toSet()
            val appsForCategory: List<AppInfo?> = if (currentCategoryIndex <= 0) {
                appList.filter { it != null && it.toComponentKey().toString() !in categorized }
            } else {
                folderList.getOrNull(currentCategoryIndex - 1)?.itemComponentKeys?.mapNotNull { keyString ->
                    ComponentKey.fromString(keyString)?.let { appsStore.getApp(it) as? AppInfo }
                } ?: emptyList()
            }
            // Categories store apps in the order they were added; sort alphabetically by label.
            val sorted = appsForCategory
                .filterNotNull()
                .sortedBy { it.title?.toString()?.lowercase() ?: "" }
            return super.addAppsWithSections(sorted, position)
        }

        if (!drawerListDefault) {
            val validApps = appList.mapNotNull { it }
            val finalCategorizedApps = categorizeAppsWithSystemAndGoogle(validApps, context)

            finalCategorizedApps.forEach { (category, apps) ->
                if (apps.size == 1) {
                    mAdapterItems.add(AdapterItem.asApp(apps.first()))
                } else {
                    val folderInfo = FolderInfo().apply {
                        title = category
                        apps.forEach { add(it) }
                    }
                    mAdapterItems.add(AdapterItem.asFolder(folderInfo))
                }
                position++
            }
        } else {
            folderList.forEach { folderEntry ->
                val resolvedApps = folderEntry.itemComponentKeys.mapNotNull { keyString ->
                    val componentKey = ComponentKey.fromString(keyString) ?: return@mapNotNull null
                    appsStore.getApp(componentKey) as? AppInfo
                }

                if (resolvedApps.size > 1) {
                    val folderInfo = FolderInfo().apply {
                        title = folderEntry.title
                        resolvedApps.forEach { add(it) }
                    }
                    mAdapterItems.add(AdapterItem.asFolder(folderInfo))
                    position++

                    if (prefs.folderApps.get()) {
                        filteredList.addAll(resolvedApps)
                    }
                }
            }
            val remainingApps = appList.filterNot { app -> filteredList.contains(app) && prefs.folderApps.get() }
            position = super.addAppsWithSections(remainingApps, position)
        }

        return position
    }

    override fun onIdpChanged(modelPropertiesChanged: Boolean) {
        onAppsUpdated()
    }
}
