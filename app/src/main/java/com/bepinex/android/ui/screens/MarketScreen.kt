package com.bepinex.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.bepinex.android.ui.components.rememberRemoteImage
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.bepinex.android.R
import com.bepinex.android.market.MarketApi
import com.bepinex.android.settings.AppSettings
import com.bepinex.android.market.MarketCategory
import com.bepinex.android.market.MarketMod
import com.bepinex.android.market.MarketTag
import com.bepinex.android.ui.theme.GlassScrollToTopButton
import com.bepinex.android.ui.theme.LocalBackdrop
import com.bepinex.android.ui.theme.LocalLiquidGlass
import com.bepinex.android.ui.theme.glassContainerColor
import com.bepinex.android.ui.theme.glassSurface
import com.bepinex.android.ui.theme.glassTopBarColors
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DecimalFormat
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MarketScreen(
    active: Boolean,
    state: MarketBrowseState,
    onModClick: (String) -> Unit,
    gameVersion: String = ""
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferChinese = remember { AppSettings.isChineseUi(context) }
    val catalog by MarketApi.mods.collectAsState()
    val mods = catalog.orEmpty()
    var categories by state::categories
    var tags by state::tags
    var isRefreshing by remember { mutableStateOf(false) }
    var loadingCatalog by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    var searchExpanded by state.searchExpanded
    var searchQuery by state.searchQuery
    var filter by state.filter
    var sort by state.sort
    var selectedAuthor by state.selectedAuthor
    var selectedCategoryId by state.selectedCategoryId
    var selectedTagId by state.selectedTagId
    var sortMenuExpanded by remember { mutableStateOf(false) }
    val listState = state.listState
    val showScrollToTop by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 120
        }
    }

    suspend fun loadMods(forceRefresh: Boolean) {
        if (loadingCatalog) return
        loadingCatalog = true
        isRefreshing = forceRefresh
        loadFailed = false
        try {
            val result = withContext(Dispatchers.IO) {
                if (!forceRefresh) MarketApi.primeCache(context)
                val loaded = MarketApi.loadMods(context, forceRefresh)
                val loadedCategories = MarketApi.loadCategories(context, forceRefresh).ifEmpty {
                    loaded.orEmpty().mapNotNull { mod ->
                        val id = mod.categoryId.trim()
                        val name = mod.categoryName.trim()
                        if (id.isEmpty() || name.isEmpty()) null else MarketCategory(id, name)
                    }.distinctBy { it.id }
                }
                val loadedTags = MarketApi.loadTags(context, forceRefresh).ifEmpty {
                    loaded.orEmpty().flatMap { it.tags }.filter { it.name.isNotBlank() }
                        .distinctBy { it.id.ifEmpty { it.name } }
                }
                Triple(loaded, loadedCategories, loadedTags)
            }
            categories = result.second
            tags = result.third
            loadFailed = result.first == null
            if (!loadFailed) state.lastLoad = MarketApi.cacheTime()
            if (forceRefresh && loadFailed) {
                android.widget.Toast.makeText(context, R.string.market_error, android.widget.Toast.LENGTH_SHORT).show()
            }
        } finally {
            loadingCatalog = false
            isRefreshing = false
        }
    }

    LaunchedEffect(state, active) {
        val lastLoad = state.lastLoad
        if (active && (lastLoad == null || !MarketApi.isCacheFresh(lastLoad))) {
            // The retained page owns the request even if the user immediately switches tabs.
            scope.launch { loadMods(forceRefresh = false) }
        }
    }
    val query = MarketQuery(
        searchQuery.trim(), filter, sort, selectedAuthor, selectedCategoryId, selectedTagId,
        preferChinese, stringResource(R.string.market_unknown_author), remember { TimeZone.getDefault().id }
    )
    LaunchedEffect(catalog, query, state, active) {
        if (!active) return@LaunchedEffect
        val source = catalog ?: return@LaunchedEffect
        val previous = state.listing
        if (previous?.source === source && previous.query == query) return@LaunchedEffect
        val next = withContext(Dispatchers.Default) { marketListing(source, query, previous) }
        if (MarketApi.cachedMods() === source) state.listing = next
    }
    // On first entry, let the controls render before composing the scrolling
    // content. Keep it mounted on subsequent visits and while returning from a detail.
    var listReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        listReady = true
    }
    // A restored search must not briefly show the default offline listing.
    var hasShownResults by remember { mutableStateOf(false) }
    val listing = state.listing?.takeIf { hasShownResults || it.query == query }
    if (listing != null && !hasShownResults) androidx.compose.runtime.SideEffect { hasShownResults = true }
    val isLoading = listing == null && !loadFailed
    val shown = listing?.query ?: query
    val showingAuthorDirectory = shown.authorsOnly
    val filteredMods = listing?.rows.orEmpty()
    val authorDirectory = listing?.authors.orEmpty()
    val browsing = shown.browsing
    val featuredMods = listing?.featured.orEmpty()
    val glass = LocalLiquidGlass.current
    val contentBackdrop = if (glass) rememberLayerBackdrop() else null
    val refractBackdrop = contentBackdrop?.let { rememberCombinedBackdrop(LocalBackdrop.current ?: it, it) }
    val showMarketBars = !isLoading && !(loadFailed && mods.isEmpty())
    val marketBars: @Composable () -> Unit = {
        MarketFilterBar(
            filter = filter,
            tags = tags,
            selectedTagId = selectedTagId,
            onFilterChange = { next ->
                if (next == MarketFilter.Author && filter == MarketFilter.Author) {
                    selectedAuthor = null
                }
                selectedTagId = null
                filter = next
            },
            onTagSelect = { tagId ->
                selectedAuthor = null
                filter = MarketFilter.All
                selectedTagId = tagId
            }
        )
        if (categories.isNotEmpty() && !showingAuthorDirectory) {
            MarketCategoryBar(
                categories = categories,
                selectedId = selectedCategoryId,
                onSelect = { selectedCategoryId = it }
            )
        }
    }

    Scaffold(
        containerColor = glassContainerColor(MaterialTheme.colorScheme.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column(
                modifier = if (glass) {
                    Modifier.glassSurface(RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp))
                } else {
                    Modifier
                }
            ) {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.market_explore),
                        fontWeight = FontWeight.SemiBold
                    )
                },
                actions = {
                    if (!showingAuthorDirectory) Box {
                        IconButton(onClick = { sortMenuExpanded = true }) {
                            Icon(
                                imageVector = Icons.Filled.Sort,
                                contentDescription = stringResource(R.string.market_sort)
                            )
                        }
                        DropdownMenu(
                            expanded = sortMenuExpanded,
                            onDismissRequest = { sortMenuExpanded = false }
                        ) {
                            MarketSort.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(option.labelRes)) },
                                    onClick = {
                                        sort = option
                                        sortMenuExpanded = false
                                    },
                                    trailingIcon = if (sort == option) {
                                        {
                                            Icon(
                                                imageVector = Icons.Filled.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    } else {
                                        null
                                    }
                                )
                            }
                        }
                    }
                    IconButton(onClick = {
                        searchExpanded = !searchExpanded
                        if (!searchExpanded) searchQuery = ""
                    }) {
                        Icon(
                            imageVector = if (searchExpanded) Icons.Filled.Close else Icons.Filled.Search,
                            contentDescription = stringResource(R.string.market_search)
                        )
                    }
                },
                windowInsets = WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Horizontal + WindowInsetsSides.Top
                ),
                colors = glassTopBarColors()
            )
            AnimatedVisibility(visible = searchExpanded) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    placeholder = {
                        Text(
                            stringResource(
                                if (showingAuthorDirectory) R.string.market_search_author
                                else R.string.market_search
                            )
                        )
                    },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = glassContainerColor(
                            MaterialTheme.colorScheme.surfaceVariant
                        ),
                        focusedContainerColor = glassContainerColor(
                            MaterialTheme.colorScheme.surfaceVariant
                        ),
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedBorderColor = MaterialTheme.colorScheme.primary
                    )
                )
            }
            if (showMarketBars) {
                marketBars()
            }
            }
        }
    ) { padding ->
        if (!listReady) return@Scaffold
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Box(Modifier.fillMaxSize()) {
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = { scope.launch { loadMods(forceRefresh = true) } },
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (contentBackdrop != null) Modifier.layerBackdrop(contentBackdrop) else Modifier)
            ) {
            when {
                isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (active) CircularProgressIndicator()
                    }
                }
                loadFailed && mods.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = stringResource(R.string.market_error),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Spacer(Modifier.height(12.dp))
                            TextButton(onClick = { scope.launch { loadMods(forceRefresh = true) } }) {
                                Text(stringResource(R.string.market_retry))
                            }
                        }
                    }
                }
                showingAuthorDirectory && authorDirectory.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.market_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                filteredMods.isEmpty() && !showingAuthorDirectory -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.market_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (showingAuthorDirectory) {
                            items(authorDirectory, key = { "author-dir-${it.first}" }) { (author, count) ->
                                MarketAuthorRow(
                                    author = author,
                                    count = count,
                                    onClick = { selectedAuthor = author }
                                )
                            }
                        } else {
                            if (browsing && featuredMods.isNotEmpty()) {
                                item(key = "hot_header") {
                                    MarketSectionHeader(
                                        title = stringResource(R.string.market_hot),
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                                    )
                                }
                                item(key = "hot_row") {
                                    LazyRow(
                                        modifier = Modifier.nestedScroll(rememberConsumeHorizontalParentScroll()),
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        items(featuredMods, key = { it.id }) { row ->
                                            val mod = row.mod
                                            MarketHotCard(
                                                mod = mod,
                                                preferChinese = preferChinese,
                                                gameVersion = gameVersion,
                                                onClick = { onModClick(mod.id) }
                                            )
                                        }
                                    }
                                }
                            }

                            if (shown.filter == MarketFilter.Author && shown.author != null) {
                                item(key = "author-back") {
                                    MarketAuthorModsHeader(
                                        author = shown.author,
                                        count = filteredMods.size,
                                        onBack = { selectedAuthor = null }
                                    )
                                }
                            } else if (!browsing) {
                                item(key = "all_header") {
                                    MarketSectionHeader(
                                        title = if (searchQuery.isNotBlank()) {
                                            stringResource(R.string.market_search_results)
                                        } else {
                                            stringResource(R.string.market_result_count, filteredMods.size)
                                        },
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            items(filteredMods, key = { it.id }, contentType = { "mod" }) { row ->
                                val mod = row.mod
                                MarketModCard(
                                    row = row,
                                    preferChinese = preferChinese,
                                    gameVersion = gameVersion,
                                    onClick = { onModClick(mod.id) },
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                        }
                    }
                }
            }
            }
            GlassScrollToTopButton(
                visible = showScrollToTop,
                onClick = { scope.launch { listState.animateScrollToItem(0) } },
                backdrop = refractBackdrop,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 16.dp)
            )
            }
        }
    }
}

@Composable
internal fun rememberMarketBrowseState(): MarketBrowseState {
    val listState = rememberLazyListState()
    val searchExpanded = rememberSaveable { mutableStateOf(false) }
    val searchQuery = rememberSaveable { mutableStateOf("") }
    val filter = rememberSaveable { mutableStateOf(MarketFilter.All) }
    val sort = rememberSaveable { mutableStateOf(MarketSort.Updated) }
    val selectedAuthor = rememberSaveable { mutableStateOf<String?>(null) }
    val selectedCategoryId = rememberSaveable { mutableStateOf<String?>(null) }
    val selectedTagId = rememberSaveable { mutableStateOf<String?>(null) }
    return remember(listState) {
        MarketBrowseState(
            listState, searchExpanded, searchQuery, filter, sort,
            selectedAuthor, selectedCategoryId, selectedTagId
        )
    }
}

internal class MarketBrowseState(
    val listState: LazyListState,
    val searchExpanded: MutableState<Boolean>,
    val searchQuery: MutableState<String>,
    val filter: MutableState<MarketFilter>,
    val sort: MutableState<MarketSort>,
    val selectedAuthor: MutableState<String?>,
    val selectedCategoryId: MutableState<String?>,
    val selectedTagId: MutableState<String?>
) {
    suspend fun prepareOffline(context: android.content.Context, unknownAuthor: String) {
        val query = MarketQuery(chinese = AppSettings.isChineseUi(context), unknownAuthor = unknownAuthor)
        withContext(Dispatchers.IO) { MarketApi.primeCache(context) }
        val source = MarketApi.cachedMods() ?: return
        val ready = withContext(Dispatchers.Default) { marketListing(source, query, null) }
        if (listing == null && source === MarketApi.cachedMods()) listing = ready
    }

    var lastLoad: Long? = null
    var listing by mutableStateOf<MarketListing?>(null)
    var categories by mutableStateOf(MarketApi.cachedCategories().orEmpty())
    var tags by mutableStateOf(MarketApi.cachedTags().orEmpty())
}

@Composable
private fun rememberConsumeHorizontalParentScroll(): NestedScrollConnection {
    return remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset = Offset(x = available.x, y = 0f)

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
                Velocity(x = available.x, y = 0f)
        }
    }
}

@Composable
private fun MarketFilterBar(
    filter: MarketFilter,
    tags: List<MarketTag>,
    selectedTagId: String?,
    onFilterChange: (MarketFilter) -> Unit,
    onTagSelect: (String?) -> Unit
) {
    val chipColors = marketGlassChipColors(
        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
        selectedLabelColor = MaterialTheme.colorScheme.primary
    )
    val allSelected = filter == MarketFilter.All && selectedTagId == null

    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .nestedScroll(rememberConsumeHorizontalParentScroll()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
    ) {
        item(key = "filter-all") {
            FilterChip(
                selected = allSelected,
                onClick = { onFilterChange(MarketFilter.All) },
                label = { Text(stringResource(R.string.market_filter_all)) },
                colors = chipColors,
                border = marketChipBorder(allSelected)
            )
        }
        item(key = "filter-featured") {
            FilterChip(
                selected = filter == MarketFilter.Featured,
                onClick = { onFilterChange(MarketFilter.Featured) },
                label = { Text(stringResource(R.string.market_filter_featured)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                colors = chipColors,
                border = marketChipBorder(filter == MarketFilter.Featured)
            )
        }
        item(key = "filter-author") {
            FilterChip(
                selected = filter == MarketFilter.Author,
                onClick = { onFilterChange(MarketFilter.Author) },
                label = { Text(stringResource(R.string.market_filter_author)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                colors = chipColors,
                border = marketChipBorder(filter == MarketFilter.Author)
            )
        }
        items(tags, key = { "tag-${it.id.ifEmpty { it.name }}" }) { tag ->
            val selected = selectedTagId != null &&
                (tag.id == selectedTagId || tag.name == selectedTagId)
            val tagColor = remember(tag.color) { parseMarketTagColor(tag.color) }
            FilterChip(
                selected = selected,
                onClick = { onTagSelect(if (selected) null else tag.id.ifEmpty { tag.name }) },
                label = { Text(tag.name) },
                colors = marketGlassChipColors(
                    selectedContainerColor = (tagColor ?: MaterialTheme.colorScheme.primary)
                        .copy(alpha = 0.16f),
                    selectedLabelColor = tagColor ?: MaterialTheme.colorScheme.primary
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selected,
                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                    selectedBorderColor = (tagColor ?: MaterialTheme.colorScheme.primary)
                        .copy(alpha = 0.45f)
                )
            )
        }
    }
}

@Composable
private fun marketGlassChipColors(
    selectedContainerColor: Color,
    selectedLabelColor: Color
) = if (LocalLiquidGlass.current) {
    FilterChipDefaults.filterChipColors(
        containerColor = Color.Transparent,
        labelColor = MaterialTheme.colorScheme.onSurface,
        iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        selectedContainerColor = selectedContainerColor,
        selectedLabelColor = selectedLabelColor
    )
} else {
    FilterChipDefaults.filterChipColors(
        selectedContainerColor = selectedContainerColor,
        selectedLabelColor = selectedLabelColor
    )
}

@Composable
private fun marketChipBorder(selected: Boolean) = FilterChipDefaults.filterChipBorder(
    enabled = true,
    selected = selected,
    borderColor = MaterialTheme.colorScheme.outlineVariant,
    selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
)

@Composable
private fun MarketCategoryBar(
    categories: List<MarketCategory>,
    selectedId: String?,
    onSelect: (String?) -> Unit
) {
    val chipColors = marketGlassChipColors(
        selectedContainerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f),
        selectedLabelColor = MaterialTheme.colorScheme.secondary
    )

    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .nestedScroll(rememberConsumeHorizontalParentScroll()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 8.dp)
    ) {
        item(key = "cat-all") {
            FilterChip(
                selected = selectedId == null,
                onClick = { onSelect(null) },
                label = { Text(stringResource(R.string.market_category_all)) },
                colors = chipColors,
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selectedId == null,
                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                    selectedBorderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)
                )
            )
        }
        items(categories, key = { it.id }) { category ->
            FilterChip(
                selected = selectedId == category.id,
                onClick = { onSelect(if (selectedId == category.id) null else category.id) },
                label = { Text(category.name) },
                colors = chipColors,
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selectedId == category.id,
                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                    selectedBorderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)
                )
            )
        }
    }
}

@Composable
private fun MarketAuthorRow(
    author: String,
    count: Int,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clickable(onClick = onClick)
            .glassSurface(MarketCardShape),
        shape = MarketCardShape,
        colors = marketCardColors(),
        elevation = marketCardElevation()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = author.ifBlank { stringResource(R.string.market_unknown_author) },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.market_result_count, count),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MarketAuthorModsHeader(
    author: String,
    count: Int,
    onBack: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onBack)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = stringResource(R.string.market_all_authors),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = author.ifBlank { stringResource(R.string.market_unknown_author) },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.market_result_count, count),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MarketSectionHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun MarketHotCard(
    mod: MarketMod,
    preferChinese: Boolean,
    gameVersion: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .width(124.dp)
            .clickable(onClick = onClick)
            .glassSurface(MarketCardShape),
        shape = MarketCardShape,
        colors = marketCardColors(),
        elevation = marketCardElevation(),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box {
                ModIcon(
                    url = mod.iconUrl,
                    name = mod.localizedName(preferChinese),
                    modifier = Modifier.size(76.dp)
                )
                if (mod.isFeatured) {
                    Icon(
                        imageVector = Icons.Filled.Whatshot,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(16.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = mod.localizedName(preferChinese),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
            if (mod.supportedVersions.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                MarketCompatibleLabel(
                    versions = mod.supportedVersions,
                    gameVersion = gameVersion,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

@Composable
private fun MarketModCard(
    row: MarketRow,
    preferChinese: Boolean,
    gameVersion: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val mod = row.mod
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .glassSurface(MarketCardShape),
        shape = MarketCardShape,
        colors = marketCardColors(),
        elevation = marketCardElevation(),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ModIcon(
                url = mod.iconUrl,
                name = mod.localizedName(preferChinese),
                modifier = Modifier.size(58.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = mod.localizedName(preferChinese),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (mod.isFeatured) {
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    MarketTagChip(mod)
                }
                Text(
                    text = buildString {
                        append(mod.displayAuthor.ifBlank { stringResource(R.string.market_unknown_author) })
                        if (mod.categoryName.isNotBlank()) {
                            append(" · ")
                            append(mod.categoryName)
                        }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (mod.tags.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    MarketApiTagRow(tags = mod.tags, maxCount = 3)
                }
                val description = row.summary
                if (description.isNotBlank()) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = formatDownloadCount(mod.downloadCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(12.dp))
                    Icon(
                        imageVector = Icons.Filled.Sync,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = relativeTimeLabel(mod.timestamp, row.updated),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (mod.supportedVersions.isNotBlank()) {
                        Spacer(Modifier.width(12.dp))
                        MarketCompatibleLabel(
                            versions = mod.supportedVersions,
                            gameVersion = gameVersion,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun MarketCompatibleLabel(
    versions: String,
    gameVersion: String,
    style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.labelSmall
) {
    if (versions.isBlank()) return
    val compatible = gameVersion.isBlank() ||
        com.bepinex.android.modpack.ModpackManager.isGameVersionCompatible(versions, gameVersion)
    Text(
        text = stringResource(R.string.market_compatible_version, versions),
        style = style,
        color = if (compatible) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.error
        },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

internal val MarketCardShape = RoundedCornerShape(18.dp)

@Composable
internal fun marketCardColors() = CardDefaults.cardColors(
    containerColor = glassContainerColor(MaterialTheme.colorScheme.surface),
    contentColor = MaterialTheme.colorScheme.onSurface
)

@Composable
internal fun marketCardElevation() = CardDefaults.cardElevation(defaultElevation = 0.dp)

@Composable
internal fun MarketApiTagRow(
    tags: List<MarketTag>,
    maxCount: Int = 4
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        tags.take(maxCount).forEach { tag ->
            MarketApiTagChip(tag)
        }
    }
}

@Composable
internal fun MarketApiTagChip(tag: MarketTag) {
    val parsed = remember(tag.color) { parseMarketTagColor(tag.color) }
    val container = parsed?.copy(alpha = 0.16f) ?: MaterialTheme.colorScheme.secondaryContainer
    val content = parsed ?: MaterialTheme.colorScheme.onSecondaryContainer
    Surface(
        shape = RoundedCornerShape(50),
        color = container
    ) {
        Text(
            text = tag.name,
            style = MaterialTheme.typography.labelSmall,
            color = content,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            maxLines = 1
        )
    }
}

private fun parseMarketTagColor(raw: String): androidx.compose.ui.graphics.Color? {
    val value = raw.trim()
    if (value.isEmpty()) return null
    return runCatching {
        androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(value))
    }.getOrNull()
}

@Composable
internal fun MarketTagChip(mod: MarketMod) {
    val scheme = MaterialTheme.colorScheme
    val (label, container, content, border) = when {
        mod.isPreposition -> Quad(
            stringResource(R.string.market_tag_preposition),
            scheme.primary.copy(alpha = 0.14f),
            scheme.primary,
            scheme.primary.copy(alpha = 0.35f)
        )
        mod.isModpack -> Quad(
            stringResource(R.string.market_tag_modpack),
            scheme.primary.copy(alpha = 0.10f),
            scheme.primary,
            scheme.primary.copy(alpha = 0.28f)
        )
        else -> Quad(
            stringResource(R.string.market_tag_mod),
            scheme.surface,
            scheme.onSurfaceVariant,
            scheme.outlineVariant
        )
    }
    val capsule = RoundedCornerShape(50)
    Surface(
        modifier = Modifier.glassSurface(capsule),
        shape = capsule,
        color = glassContainerColor(container),
        border = BorderStroke(1.dp, border)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = content,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            maxLines = 1
        )
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

private object LauncherIcon {
    @Volatile private var icon: ImageBitmap? = null

    fun get(context: android.content.Context): ImageBitmap = icon ?: synchronized(this) {
        icon ?: context.applicationInfo.loadIcon(context.packageManager).toBitmap().asImageBitmap().also { icon = it }
    }
}

@Composable
internal fun ModIcon(
    url: String?,
    name: String,
    modifier: Modifier = Modifier
) {
    val size = with(LocalDensity.current) { 76.dp.roundToPx() }
    val bitmap = rememberRemoteImage(url, size)
    val context = LocalContext.current
    val fallbackIcon = remember(context) { LauncherIcon.get(context) }
    Surface(
        modifier = modifier.clip(RoundedCornerShape(14.dp)),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        Image(
            bitmap = bitmap ?: fallbackIcon,
            contentDescription = name,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
    }
}

@Composable
internal fun relativeTimeLabel(raw: String): String {
    return relativeTimeLabel(raw, remember(raw) { MarketDates().parse(raw) })
}

@Composable
private fun relativeTimeLabel(raw: String, parsed: Long?): String {
    if (parsed == null) return raw.take(10).ifBlank { raw }
    val minutes = ((System.currentTimeMillis() - parsed) / 60_000L).toInt().coerceAtLeast(0)
    return when {
        minutes < 1 -> stringResource(R.string.market_time_just_now)
        minutes < 60 -> stringResource(R.string.market_time_minutes, minutes)
        minutes < 60 * 24 -> stringResource(R.string.market_time_hours, minutes / 60)
        else -> stringResource(R.string.market_time_days, minutes / (60 * 24))
    }
}

internal fun formatDownloadCount(raw: String): String {
    val number = raw.toLongOrNull() ?: return raw.ifBlank { "0" }
    return DecimalFormat("#,###").format(number)
}
