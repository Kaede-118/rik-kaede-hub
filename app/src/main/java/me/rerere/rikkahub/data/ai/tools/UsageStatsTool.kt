package me.rerere.rikkahub.data.ai.tools

import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.datastore.ModelPrice
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.model.estimatedCostOf
import me.rerere.rikkahub.data.model.resolveModelPrice

/**
 * 用量统计查询工具。
 *
 * 让模型能自己查「花了多少 token、花了多少钱、哪些模型没配价」。
 * 成本与统计页同口径：按模型单价现算，找不到单价时回退全局单价。
 */
fun createUsageStatsTool(database: AppDatabase, settingsStore: SettingsStore): Tool = Tool(
    name = "usage_stats",
    description = "Query local token usage and cost statistics.\n\n" +
        "Returns prompt/completion/cached tokens, estimated cost (CNY), and per-model / " +
        "per-source / per-day breakdowns. Cost is computed from each model's configured price; " +
        "models without a price are listed in unpricedModels and their usage is excluded from cost.\n\n" +
        "Args:\n" +
        "- range: 7d | 30d | 90d | all (default 30d)\n" +
        "- model: optional model id or API name filter (case-insensitive substring)\n" +
        "- group_by: model | source | day | month (default model)",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("range", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray { add("7d"); add("30d"); add("90d"); add("all") })
                    put("description", "Time range (default 30d)")
                })
                put("model", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional model id or name filter")
                })
                put("group_by", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray { add("model"); add("source"); add("day"); add("month") })
                    put("description", "Breakdown dimension (default model)")
                })
            },
            // 必须显式给空数组：required 为 null 时序列化成 null，
            // 部分上游（Pydantic 校验）会直接拒绝整个 tools 字段
            required = emptyList(),
        )
    },
    execute = { args ->
        val obj = args.jsonObject
        val range = obj["range"]?.jsonPrimitive?.contentOrNull ?: "30d"
        val days = when (range) {
            "7d" -> 7L
            "90d" -> 90L
            "all" -> null
            else -> 30L
        }
        val since = days?.let { System.currentTimeMillis() - it * 86_400_000L } ?: 0L
        val filter = obj["model"]?.jsonPrimitive?.contentOrNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.lowercase()
        val groupBy = obj["group_by"]?.jsonPrimitive?.contentOrNull ?: "model"
        val settings = settingsStore.settingsFlow.first()
        val dao = database.usageRecordDao()

        val modelRows = dao.getTotalsByModel(since).filter { row ->
            filter == null || row.modelId?.lowercase()?.contains(filter) == true ||
                row.modelName?.lowercase()?.contains(filter) == true
        }
        val totals = dao.getTotals(since)

        var unpriced = 0
        var totalCost = 0.0
        var hasPriced = false
        val modelGroups = modelRows.map { row ->
            val price = resolveModelPrice(settings, row.modelId, row.modelName)
            val cost = price?.let {
                estimatedCostOf(it, row.promptTokens, row.cachedTokens, row.completionTokens)
            }
            if (cost == null) unpriced++ else {
                totalCost += cost
                hasPriced = true
            }
            buildJsonObject {
                put("modelId", row.modelId ?: "")
                put("modelName", row.modelName ?: "")
                put("promptTokens", row.promptTokens)
                put("completionTokens", row.completionTokens)
                put("cachedTokens", row.cachedTokens)
                if (cost != null) put("costYuan", cost)
            }
        }

        val groupArray = when (groupBy) {
            "day" -> {
                val bucketRows = dao.getTotalsByBucketAndModel("%Y-%m-%d", since)
                val byBucket = bucketRows.groupBy { it.bucket }
                buildJsonArray {
                    byBucket.toSortedMap().forEach { (bucket, rows) ->
                        add(bucketJson(bucket, rows, settings))
                    }
                }
            }
            "month" -> {
                val bucketRows = dao.getTotalsByBucketAndModel("%Y-%m", since)
                val byBucket = bucketRows.groupBy { it.bucket }
                buildJsonArray {
                    byBucket.toSortedMap().forEach { (bucket, rows) ->
                        add(bucketJson(bucket, rows, settings))
                    }
                }
            }
            "source" -> {
                val sourceRows = dao.getTotalsBySourceAndModel(since)
                val bySource = sourceRows.groupBy { it.source }
                buildJsonArray {
                    dao.getTotalsBySource(since).forEach { source ->
                        val rows = bySource[source.source].orEmpty()
                        val priced = rows.mapNotNull { row ->
                            resolveModelPrice(settings, row.modelId, row.modelName)?.let { price ->
                                estimatedCostOf(price, row.promptTokens, row.cachedTokens, row.completionTokens)
                            }
                        }
                        add(buildJsonObject {
                            put("source", source.source)
                            put("promptTokens", source.promptTokens)
                            put("completionTokens", source.completionTokens)
                            put("cachedTokens", source.cachedTokens)
                            if (priced.isNotEmpty()) put("costYuan", priced.sum())
                        })
                    }
                }
            }
            else -> JsonArray(modelGroups)
        }

        listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    put("range", range)
                    put("modelFilter", filter ?: "")
                    put("groupBy", groupBy)
                    put("totalPromptTokens", totals.promptTokens)
                    put("totalCompletionTokens", totals.completionTokens)
                    put("totalCachedTokens", totals.cachedTokens)
                    if (hasPriced) put("knownCostYuan", totalCost)
                    put("unpricedModels", unpriced)
                    put("groups", groupArray)
                }.toString()
            )
        )
    }
)

private fun bucketJson(
    bucket: String,
    rows: List<BucketModelRow>,
    settings: me.rerere.rikkahub.data.datastore.Settings,
): kotlinx.serialization.json.JsonElement {
    var cost = 0.0
    var priced = false
    rows.forEach { row ->
        val price = resolveModelPrice(settings, row.modelId, row.modelName) ?: return@forEach
        cost += estimatedCostOf(price, row.promptTokens, row.cachedTokens, row.completionTokens)
        priced = true
    }
    return buildJsonObject {
        put("bucket", bucket)
        put("promptTokens", rows.sumOf { it.promptTokens })
        put("completionTokens", rows.sumOf { it.completionTokens })
        put("cachedTokens", rows.sumOf { it.cachedTokens })
        if (priced) put("costYuan", cost)
    }
}

private typealias BucketModelRow = me.rerere.rikkahub.data.db.dao.BucketModelUsage

/**
 * 模型单价维护工具。
 *
 * 模型价格经常查不到，所以让模型可以自己补：先 list 看现状，再 set 写单价。
 * 单价单位是「元 / 百万 token」。
 */
fun createModelPriceTool(settingsStore: SettingsStore): Tool = Tool(
    name = "model_price",
    description = "Read or update per-model token prices (CNY per 1M tokens).\n\n" +
        "Use this when usage_stats reports unpricedModels, or when the user asks about model pricing.\n" +
        "Prices are keyed by model UUID or API model id; a model-level price overrides the global price.\n\n" +
        "Actions:\n" +
        "- list: show global price and all per-model prices\n" +
        "- set: upsert a per-model price (model, input_price, cache_price, output_price)\n" +
        "- delete: remove a per-model price (model)\n\n" +
        "Units are CNY per 1,000,000 tokens.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("action", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray { add("list"); add("set"); add("delete") })
                    put("description", "list | set | delete")
                })
                put("model", buildJsonObject {
                    put("type", "string")
                    put("description", "Model UUID or API model id (set/delete)")
                })
                put("input_price", buildJsonObject {
                    put("type", "number")
                    put("description", "Input price, CNY per 1M tokens (set)")
                })
                put("cache_price", buildJsonObject {
                    put("type", "number")
                    put("description", "Cached-input price, CNY per 1M tokens (set)")
                })
                put("output_price", buildJsonObject {
                    put("type", "number")
                    put("description", "Output price, CNY per 1M tokens (set)")
                })
            },
            required = listOf("action"),
        )
    },
    execute = { args ->
        val obj = args.jsonObject
        val action = obj["action"]?.jsonPrimitive?.contentOrNull ?: "list"
        when (action) {
            "set" -> {
                val model = obj["model"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?: error("model is required for set")
                val input = obj["input_price"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val cache = obj["cache_price"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val output = obj["output_price"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                settingsStore.update { settings ->
                    settings.copy(
                        modelPrices = settings.modelPrices + (
                            model to ModelPrice(
                                cachePricePerMillion = cache.coerceAtLeast(0.0),
                                inputPricePerMillion = input.coerceAtLeast(0.0),
                                outputPricePerMillion = output.coerceAtLeast(0.0),
                            )
                            )
                    )
                }
                listOf(
                    UIMessagePart.Text(
                        "Set price for $model: input=$input, cache=$cache, output=$output (CNY / 1M tokens)"
                    )
                )
            }
            "delete" -> {
                val model = obj["model"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?: error("model is required for delete")
                settingsStore.update { settings ->
                    settings.copy(modelPrices = settings.modelPrices - model)
                }
                listOf(UIMessagePart.Text("Removed per-model price for $model"))
            }
            else -> {
                val settings = settingsStore.settingsFlow.first()
                listOf(
                    UIMessagePart.Text(
                        buildJsonObject {
                            put("global", buildJsonObject {
                                put("inputPrice", settings.costSetting.inputPricePerMillion)
                                put("cachePrice", settings.costSetting.cachePricePerMillion)
                                put("outputPrice", settings.costSetting.outputPricePerMillion)
                            })
                            put("models", buildJsonObject {
                                settings.modelPrices.forEach { (key, price) ->
                                    put(key, buildJsonObject {
                                        put("inputPrice", price.inputPricePerMillion)
                                        put("cachePrice", price.cachePricePerMillion)
                                        put("outputPrice", price.outputPricePerMillion)
                                    })
                                }
                            })
                        }.toString()
                    )
                )
            }
        }
    }
)
