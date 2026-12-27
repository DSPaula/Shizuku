package moe.shizuku.manager.management

import android.content.pm.PackageInfo
import android.os.Bundle
import android.util.TypedValue
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.appcompat.widget.SearchView
import androidx.recyclerview.widget.RecyclerView.AdapterDataObserver
import moe.shizuku.manager.R
import moe.shizuku.manager.app.AppBarActivity
import moe.shizuku.manager.authorization.AuthorizationManager
import moe.shizuku.manager.databinding.AppsActivityBinding
import rikka.lifecycle.Status
import rikka.recyclerview.addEdgeSpacing
import rikka.recyclerview.fixEdgeEffect
import rikka.shizuku.Shizuku
import java.util.*

class ApplicationManagementActivity : AppBarActivity() {

    private enum class FilterMode {
        ALL,
        GRANTED,
        DENIED
    }

    private val viewModel by appsViewModel()
    private val adapter = AppsAdapter()

    private var allPackages: List<PackageInfo> = emptyList()
    private var labelCache: Map<String, String> = emptyMap()
    private var currentQuery: String = ""
    private var currentFilter: FilterMode = FilterMode.ALL

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        if (!isFinishing) {
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!Shizuku.pingBinder()) {
            finish()
            return
        }

        val binding = AppsActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        viewModel.packages.observe(this) {
            when (it.status) {
                Status.SUCCESS -> {
                    val data = it.data.orEmpty()
                    allPackages = data
                    val pm = packageManager
                    labelCache = data.associate { pi ->
                        val uid = pi.applicationInfo?.uid ?: 0
                        val label = pi.applicationInfo?.loadLabel(pm)?.toString().orEmpty()
                        cacheKey(pi.packageName, uid) to label
                    }
                    applyFilters()
                }
                Status.ERROR -> {
                    finish()
                    val tr = it.error
                    Toast.makeText(this, Objects.toString(tr, "unknown"), Toast.LENGTH_SHORT).show()
                    tr.printStackTrace()
                }
                Status.LOADING -> {

                }
            }
        }
        if (viewModel.packages.value == null) {
            viewModel.load()
        }

        val recyclerView = binding.list
        recyclerView.adapter = adapter
        recyclerView.fixEdgeEffect()
        recyclerView.addEdgeSpacing(top = 8f, bottom = 8f, unit = TypedValue.COMPLEX_UNIT_DIP)

        adapter.registerAdapterDataObserver(object : AdapterDataObserver() {
            override fun onItemRangeChanged(positionStart: Int, itemCount: Int, payload: Any?) {
                viewModel.load(true)
            }
        })

        Shizuku.addBinderDeadListener(binderDeadListener)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.apps, menu)

        val searchItem = menu.findItem(R.id.action_search)
        val searchView = searchItem?.actionView as? SearchView
        searchView?.queryHint = getString(R.string.apps_search_hint)
        if (currentQuery.isNotEmpty()) {
            searchItem?.expandActionView()
            searchView?.setQuery(currentQuery, false)
        }
        searchView?.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean {
                currentQuery = query.orEmpty().trim()
                applyFilters()
                return true
            }

            override fun onQueryTextChange(newText: String?): Boolean {
                currentQuery = newText.orEmpty().trim()
                applyFilters()
                return true
            }
        })

        when (currentFilter) {
            FilterMode.ALL -> menu.findItem(R.id.action_filter_all)?.isChecked = true
            FilterMode.GRANTED -> menu.findItem(R.id.action_filter_granted)?.isChecked = true
            FilterMode.DENIED -> menu.findItem(R.id.action_filter_denied)?.isChecked = true
        }
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_filter_all -> {
                currentFilter = FilterMode.ALL
                item.isChecked = true
                applyFilters()
                true
            }
            R.id.action_filter_granted -> {
                currentFilter = FilterMode.GRANTED
                item.isChecked = true
                applyFilters()
                true
            }
            R.id.action_filter_denied -> {
                currentFilter = FilterMode.DENIED
                item.isChecked = true
                applyFilters()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun applyFilters() {
        val query = currentQuery
        val filtered = allPackages.filter { pi ->
            val ai = pi.applicationInfo ?: return@filter false
            val uid = ai.uid

            val matchesFilter = when (currentFilter) {
                FilterMode.ALL -> true
                FilterMode.GRANTED -> runCatching {
                    AuthorizationManager.granted(pi.packageName, uid)
                }.getOrDefault(false)
                FilterMode.DENIED -> !runCatching {
                    AuthorizationManager.granted(pi.packageName, uid)
                }.getOrDefault(false)
            }
            if (!matchesFilter) return@filter false

            if (query.isEmpty()) return@filter true

            val label = labelCache[cacheKey(pi.packageName, uid)].orEmpty()
            label.contains(query, ignoreCase = true) ||
                pi.packageName.contains(query, ignoreCase = true)
        }

        adapter.updateData(filtered)
        supportActionBar?.subtitle = if (query.isNotEmpty() || currentFilter != FilterMode.ALL) {
            "${filtered.size} / ${allPackages.size}"
        } else {
            null
        }
    }

    private fun cacheKey(packageName: String, uid: Int): String = "$packageName:$uid"

    override fun onDestroy() {
        super.onDestroy()

        Shizuku.removeBinderDeadListener(binderDeadListener)
    }

    override fun onResume() {
        super.onResume()
        adapter.notifyDataSetChanged()
    }
}
