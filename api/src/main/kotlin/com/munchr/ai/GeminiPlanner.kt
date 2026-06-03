package com.munchr.ai

interface GeminiPlanner {
    suspend fun generateWeeklyPlanJson(systemPrompt: String, userPrompt: String): String
}
