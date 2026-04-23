package com.munchr.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class FakePlan(
    val days: List<FakeDay>,
)

@Serializable
private data class FakeDay(
    val day: String,
    val recipeTitle: String,
    val cookbookTitle: String?,
    val pageStart: Int?,
    val notes: String,
)

class FakeGeminiPlanner : GeminiPlanner {
    private val json = Json { prettyPrint = true }

    override suspend fun generateWeeklyPlanJson(systemPrompt: String, userPrompt: String): String {
        val plan = FakePlan(
            days = listOf(
                FakeDay("Monday", "Fake pasta night", "Demo cookbook", 12, "Placeholder while USE_FAKE_AI=true"),
                FakeDay("Tuesday", "Fake sheet-pan dinner", "Demo cookbook", 34, "Placeholder"),
                FakeDay("Wednesday", "Fake soup", null, null, "Placeholder"),
                FakeDay("Thursday", "Fake stir-fry", null, null, "Placeholder"),
                FakeDay("Friday", "Fake pizza", null, null, "Placeholder"),
                FakeDay("Saturday", "Fake brunch bake", null, null, "Placeholder"),
                FakeDay("Sunday", "Fake roast / leftovers", null, null, "Placeholder"),
            ),
        )
        return json.encodeToString(plan)
    }
}
