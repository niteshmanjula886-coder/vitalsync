package com.simats.vitalsync.data.nutrition

import com.simats.vitalsync.data.FoodCategory
import com.simats.vitalsync.data.FoodItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IfctUsdaNutritionEngineTest {

    @Test
    fun normalizeFoodText_handlesAliasesPunctuationAndCase() {
        assertEquals("idli", IfctUsdaNutritionEngine.normalizeFoodText("  IDLY!! "))
        assertEquals("chapati", IfctUsdaNutritionEngine.normalizeFoodText("Chapathi"))
        assertEquals("dosa", IfctUsdaNutritionEngine.normalizeFoodText("Dosai"))
        assertEquals("sambar", IfctUsdaNutritionEngine.normalizeFoodText("Sambhar"))
    }

    @Test
    fun parseFoodQuery_extractsPrefixAndSuffixQuantitiesAndUnits() {
        val prefixCount = IfctUsdaNutritionEngine.parseFoodQuery("2 idly")
        assertEquals(2f, prefixCount.quantity, 0.001f)
        assertEquals(PortionUnit.NONE, prefixCount.unit)
        assertEquals("idli", prefixCount.normalizedFoodName)

        val prefixGrams = IfctUsdaNutritionEngine.parseFoodQuery("150g paneer")
        assertEquals(150f, prefixGrams.quantity, 0.001f)
        assertEquals(PortionUnit.GRAM, prefixGrams.unit)
        assertEquals("paneer", prefixGrams.normalizedFoodName)

        val suffixGrams = IfctUsdaNutritionEngine.parseFoodQuery("chicken breast 200 g")
        assertEquals(200f, suffixGrams.quantity, 0.001f)
        assertEquals(PortionUnit.GRAM, suffixGrams.unit)
        assertEquals("chicken breast", suffixGrams.normalizedFoodName)

        val katoriQuery = IfctUsdaNutritionEngine.parseFoodQuery("1.5 katori dal")
        assertEquals(1.5f, katoriQuery.quantity, 0.001f)
        assertEquals(PortionUnit.BOWL, katoriQuery.unit)
        assertEquals("dal", katoriQuery.normalizedFoodName)
    }

    @Test
    fun parseFoodQuery_handlesMalformedZeroAndEmptyInputsSafely() {
        val zeroPrefix = IfctUsdaNutritionEngine.parseFoodQuery("0 chapathi")
        assertTrue(zeroPrefix.quantity > 0f)
        assertEquals("chapati", zeroPrefix.normalizedFoodName)

        val blankQuery = IfctUsdaNutritionEngine.parseFoodQuery("   ")
        assertTrue(blankQuery.normalizedFoodName.isEmpty())
        assertTrue(blankQuery.normalizedTokens.isEmpty())
    }

    @Test
    fun searchAndRankFoods_prioritizesIfctExactAndAliasMatchesBeforePartialAndUsda() {
        val catalog = IfctUsdaNutritionEngine.defaultCatalogFoodItems()

        val idlyMatches = IfctUsdaNutritionEngine.searchAndRankFoods("2 idly", catalog)
        assertTrue(idlyMatches.isNotEmpty())
        assertEquals(NutritionSource.IFCT, idlyMatches.first().scaled.source)
        assertTrue(idlyMatches.first().foodItem.name.contains("Idli", ignoreCase = true))
        assertFalse(idlyMatches.first().foodItem.name.contains("Sambar", ignoreCase = true))

        val chickenMatches = IfctUsdaNutritionEngine.searchAndRankFoods("150g chicken breast", catalog)
        assertTrue(chickenMatches.isNotEmpty())
        assertEquals(NutritionSource.USDA, chickenMatches.first().scaled.source)
        assertTrue(chickenMatches.first().foodItem.name.contains("Chicken Breast", ignoreCase = true))
    }

    @Test
    fun scaleFoodItemForQuery_scalesByGramsAndProtectsZeroServingSize() {
        val brokenItem = FoodItem(
            id = "broken_01",
            name = "Test Oats",
            category = FoodCategory.VEGAN,
            servingSizeAmount = 0f,
            servingUnit = "g",
            calories = 380,
            proteinGrams = 13f,
            carbsGrams = 66f,
            fatGrams = 7f,
            isCustom = false,
            source = NutritionSource.USDA
        )

        val parsed = IfctUsdaNutritionEngine.parseFoodQuery("50g test oats")
        val scaled = IfctUsdaNutritionEngine.scaleFoodItemForQuery(brokenItem, parsed)

        assertTrue(scaled.servingMultiplier.isFinite())
        assertTrue(scaled.servingMultiplier > 0f)
        assertTrue(scaled.portionWeightGrams.isFinite())
        assertTrue(scaled.calories >= 0)
        assertTrue(scaled.proteinGrams.isFinite())
        assertTrue(scaled.carbsGrams.isFinite())
        assertTrue(scaled.fatGrams.isFinite())
    }

    @Test
    fun analyzeMultiItemMeal_combinesIfctAndUsdaItemsAccurately() {
        val summary = IfctUsdaNutritionEngine.analyzeMultiItemMeal("2 idly, 150g chicken breast")
        assertTrue(summary.itemCount >= 2)
        assertTrue(summary.matchedCount >= 2)
        assertTrue(summary.calories > 200)
        assertTrue(summary.proteinGrams > 30f)
        assertTrue(summary.primarySource.contains(NutritionSource.IFCT))
        assertTrue(summary.primarySource.contains(NutritionSource.USDA))
    }
}
