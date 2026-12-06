package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel

/** 价格输入框的显示文本：0 显示为空，避免用户要先删掉一个 0 */
private fun priceText(value: Double): String = if (value <= 0.0) "" else value.toString()

/**
 * 成本预估设置页：填写缓存 / 输入 / 输出的 token 单价（元 / 百万 token）。
 *
 * 修改即时写入 Settings，消息统计与详情窗口会按当前价格重新计算。
 */
@Composable
fun SettingCostPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val cost = settings.costSetting

    var cachePrice by remember { mutableStateOf(priceText(cost.cachePricePerMillion)) }
    var inputPrice by remember { mutableStateOf(priceText(cost.inputPricePerMillion)) }
    var outputPrice by remember { mutableStateOf(priceText(cost.outputPricePerMillion)) }

    // 设置从磁盘加载或其他入口改动时同步输入框；用户正在合法输入时不打扰
    LaunchedEffect(cost.cachePricePerMillion) {
        if ((cachePrice.toDoubleOrNull() ?: 0.0) != cost.cachePricePerMillion) {
            cachePrice = priceText(cost.cachePricePerMillion)
        }
    }
    LaunchedEffect(cost.inputPricePerMillion) {
        if ((inputPrice.toDoubleOrNull() ?: 0.0) != cost.inputPricePerMillion) {
            inputPrice = priceText(cost.inputPricePerMillion)
        }
    }
    LaunchedEffect(cost.outputPricePerMillion) {
        if ((outputPrice.toDoubleOrNull() ?: 0.0) != cost.outputPricePerMillion) {
            outputPrice = priceText(cost.outputPricePerMillion)
        }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_page_cost)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding + PaddingValues(8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.setting_cost_title)) },
                ) {
                    formItem(
                        headlineContent = { Text(stringResource(R.string.setting_cost_cache_price)) },
                        supportingContent = { Text(stringResource(R.string.setting_cost_unit)) },
                    ) {
                        OutlinedTextField(
                            value = cachePrice,
                            onValueChange = { text ->
                                cachePrice = text
                                val value = text.toDoubleOrNull() ?: 0.0
                                vm.updateSettings {
                                    it.copy(costSetting = it.costSetting.copy(cachePricePerMillion = value))
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    formItem(
                        headlineContent = { Text(stringResource(R.string.setting_cost_input_price)) },
                        supportingContent = { Text(stringResource(R.string.setting_cost_unit)) },
                    ) {
                        OutlinedTextField(
                            value = inputPrice,
                            onValueChange = { text ->
                                inputPrice = text
                                val value = text.toDoubleOrNull() ?: 0.0
                                vm.updateSettings {
                                    it.copy(costSetting = it.costSetting.copy(inputPricePerMillion = value))
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    formItem(
                        headlineContent = { Text(stringResource(R.string.setting_cost_output_price)) },
                        supportingContent = { Text(stringResource(R.string.setting_cost_unit)) },
                    ) {
                        OutlinedTextField(
                            value = outputPrice,
                            onValueChange = { text ->
                                outputPrice = text
                                val value = text.toDoubleOrNull() ?: 0.0
                                vm.updateSettings {
                                    it.copy(costSetting = it.costSetting.copy(outputPricePerMillion = value))
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            item {
                Text(
                    text = stringResource(R.string.setting_cost_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
    }
}
