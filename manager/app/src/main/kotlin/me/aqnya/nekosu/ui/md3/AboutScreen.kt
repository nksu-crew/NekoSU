package me.aqnya.nekosu.ui.md3

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.ui.viewmodel.AboutViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

private const val MD3_REPO_URL = "https://github.com/nksu-crew/NekoSU"
private const val MD3_ABOUT_TAG = "NekoSU/About"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Md3AboutScreen(
    onBack: () -> Unit,
    onOpenOpenSource: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val viewModel = appViewModel<AboutViewModel> { AboutViewModel(it) }
    val versionName by viewModel.versionName.collectAsState()
    val unknown = stringResource(R.string.about_unknown_version)
    val cs = MaterialTheme.colorScheme
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.about), fontWeight = FontWeight.SemiBold) },
                navigationIcon = { Md3BackButton(onClick = onBack) },
                scrollBehavior = scrollBehavior,
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = cs.surfaceContainer,
                        scrolledContainerColor = cs.surfaceContainer,
                    ),
            )
        },
        containerColor = cs.surfaceContainer,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding =
                PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = innerPadding.calculateBottomPadding() + 28.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "information") {
                Md3SectionHeader(stringResource(R.string.about_information))
                Md3GroupColumn {
                    Md3GroupItem(index = 0, count = 2) {
                        Md3PreferenceRow(
                            title = stringResource(R.string.home_manager_version),
                            value = versionName ?: unknown,
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Info,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                        )
                    }
                    Md3GroupItem(index = 1, count = 2) {
                        Md3PreferenceRow(
                            title = stringResource(R.string.about_license),
                            value = stringResource(R.string.about_license_value),
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Description,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                        )
                    }
                }
            }

            item(key = "project") {
                Md3SectionHeader(stringResource(R.string.about_project))
                Md3GroupColumn {
                    Md3GroupItem(index = 0, count = 2) {
                        Md3PreferenceRow(
                            title = stringResource(R.string.about_repository),
                            subtitle = stringResource(R.string.about_repository_summary),
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.Code,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            chevron = true,
                            onClick = { md3OpenUrl(context, MD3_REPO_URL) },
                        )
                    }
                    Md3GroupItem(index = 1, count = 2) {
                        Md3PreferenceRow(
                            title = stringResource(R.string.about_open_source),
                            subtitle = stringResource(R.string.about_open_source_summary),
                            leading = {
                                Icon(
                                    imageVector = Icons.TwoTone.AutoAwesome,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            chevron = true,
                            onClick = onOpenOpenSource,
                        )
                    }
                }
            }
        }
    }
}

private fun md3OpenUrl(
    context: Context,
    url: String,
) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        Log.w(MD3_ABOUT_TAG, "cannot open $url", e)
    }
}
