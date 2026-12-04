package com.simats.vitalsync.data.nutrition

import com.simats.vitalsync.data.FoodCategory
import com.simats.vitalsync.data.FoodItem
import kotlin.math.roundToInt

object NutritionSource {
    const val IFCT = "IFCT"
    const val USDA = "USDA"
    const val CUSTOM = "CUSTOM"
}

enum class PortionUnit(val displayLabel: String) {
    GRAM("g"),
    KILOGRAM("kg"),
    ML("ml"),
    LITER("L"),
    CUP("cup"),
    BOWL("bowl"),
    PIECE("piece"),
    SLICE("slice"),
    PLATE("plate"),
    SCOOP("scoop"),
    SERVING("serving"),
    NONE("")
}

data class ParsedFoodQuery(
    val quantity: Float,
    val unit: PortionUnit,
    val rawUnitToken: String,
    val foodNameRaw: String,
    val normalizedFoodName: String,
    val normalizedTokens: List<String>
)

data class ScaledNutritionResult(
    val foodItem: FoodItem,
    val source: String,
    val servingMultiplier: Float,
    val portionWeightGrams: Float,
    val portionSummary: String,
    val calories: Int,
    val proteinGrams: Float,
    val carbsGrams: Float,
    val fatGrams: Float
)

data class RankedFoodMatch(
    val foodItem: FoodItem,
    val scaled: ScaledNutritionResult,
    val score: Int
)

data class MultiItemNutritionSummary(
    val calories: Int,
    val proteinGrams: Float,
    val carbsGrams: Float,
    val fatGrams: Float,
    val primarySource: String,
    val itemCount: Int,
    val matchedCount: Int,
    val breakdownLabel: String
)

internal data class NutritionCatalogEntry(
    val id: String,
    val name: String,
    val aliases: List<String>,
    val source: String,
    val category: FoodCategory,
    val defaultServingWeightG: Float,
    val defaultServingLabel: String,
    val caloriesPer100: Float,
    val proteinPer100: Float,
    val carbsPer100: Float,
    val fatPer100: Float,
    val pieceWeightG: Float? = null,
    val cupWeightG: Float? = null,
    val bowlWeightG: Float? = null,
    val plateWeightG: Float? = null,
    val scoopWeightG: Float? = null,
    val isLiquidMl: Boolean = false
) {
    fun toFoodItem(): FoodItem {
        val safeServing = sanitizePositive(defaultServingWeightG, 100f)
        val scale = safeServing / 100f
        return FoodItem(
            id = id,
            name = name,
            category = category,
            servingSizeAmount = safeServing,
            servingUnit = defaultServingLabel,
            calories = (sanitizeNonNegative(caloriesPer100) * scale).roundToInt(),
            proteinGrams = round1(sanitizeNonNegative(proteinPer100) * scale),
            carbsGrams = round1(sanitizeNonNegative(carbsPer100) * scale),
            fatGrams = round1(sanitizeNonNegative(fatPer100) * scale),
            isCustom = false,
            source = source
        )
    }
}

private fun sanitizeNonNegative(v: Float): Float =
    if (v.isFinite() && v >= 0f) v else 0f

private fun sanitizePositive(v: Float, fallback: Float): Float =
    if (v.isFinite() && v > 0f) v else fallback

private fun round1(value: Float): Float {
    val clean = sanitizeNonNegative(value)
    return (clean * 10f).roundToInt() / 10f
}

/**
 * IFCT-first -> USDA nutrition classification, query normalization, alias resolution,
 * portion/unit parsing, candidate ranking, and safe macro scaling engine.
 */
object IfctUsdaNutritionEngine {

    private val SPELLING_ALIASES: Map<String, String> = mapOf(
        "idly" to "idli",
        "idlys" to "idli",
        "idlis" to "idli",
        "chapathi" to "chapati",
        "chapathis" to "chapati",
        "chappati" to "chapati",
        "chappathi" to "chapati",
        "chappatis" to "chapati",
        "chapatis" to "chapati",
        "rotti" to "roti",
        "rotis" to "roti",
        "phulka" to "phulka",
        "phulkas" to "phulka",
        "fulka" to "phulka",
        "dosai" to "dosa",
        "thosai" to "dosa",
        "dosas" to "dosa",
        "sambhar" to "sambar",
        "sambaar" to "sambar",
        "daal" to "dal",
        "dhal" to "dal",
        "dahl" to "dal",
        "biriyani" to "biryani",
        "briyani" to "biryani",
        "panner" to "paneer",
        "panir" to "paneer",
        "parotta" to "paratha",
        "parota" to "paratha",
        "parathas" to "paratha",
        "dahi" to "curd",
        "thayir" to "curd",
        "yoghurt" to "yogurt",
        "uppuma" to "upma",
        "aval" to "poha",
        "avalakki" to "poha",
        "vadai" to "vada",
        "medhu" to "medu",
        "chhole" to "chole",
        "anda" to "egg",
        "eggs" to "egg",
        "whites" to "white",
        "chawal" to "rice",
        "chaval" to "rice",
        "sadam" to "rice",
        "badam" to "almonds",
        "almond" to "almonds",
        "bananas" to "banana",
        "apples" to "apple",
        "oatsmeal" to "oatmeal",
        "soya" to "soy",
        "chaas" to "buttermilk",
        "katori" to "bowl"
    )

    private val UNIT_TOKEN_MAP: Map<String, PortionUnit> = mapOf(
        "g" to PortionUnit.GRAM,
        "gm" to PortionUnit.GRAM,
        "gms" to PortionUnit.GRAM,
        "gram" to PortionUnit.GRAM,
        "grams" to PortionUnit.GRAM,
        "kg" to PortionUnit.KILOGRAM,
        "kilo" to PortionUnit.KILOGRAM,
        "kilos" to PortionUnit.KILOGRAM,
        "kilogram" to PortionUnit.KILOGRAM,
        "kilograms" to PortionUnit.KILOGRAM,
        "ml" to PortionUnit.ML,
        "milliliter" to PortionUnit.ML,
        "milliliters" to PortionUnit.ML,
        "l" to PortionUnit.LITER,
        "liter" to PortionUnit.LITER,
        "liters" to PortionUnit.LITER,
        "cup" to PortionUnit.CUP,
        "cups" to PortionUnit.CUP,
        "bowl" to PortionUnit.BOWL,
        "bowls" to PortionUnit.BOWL,
        "katori" to PortionUnit.BOWL,
        "katoris" to PortionUnit.BOWL,
        "piece" to PortionUnit.PIECE,
        "pieces" to PortionUnit.PIECE,
        "pc" to PortionUnit.PIECE,
        "pcs" to PortionUnit.PIECE,
        "slice" to PortionUnit.SLICE,
        "slices" to PortionUnit.SLICE,
        "plate" to PortionUnit.PLATE,
        "plates" to PortionUnit.PLATE,
        "scoop" to PortionUnit.SCOOP,
        "scoops" to PortionUnit.SCOOP,
        "serving" to PortionUnit.SERVING,
        "servings" to PortionUnit.SERVING,
        "pack" to PortionUnit.SERVING,
        "packet" to PortionUnit.SERVING,
        "packets" to PortionUnit.SERVING
    )

    internal val IFCT_CATALOG: List<NutritionCatalogEntry> = listOf(
        NutritionCatalogEntry(
            id = "f10",
            name = "Idli (Steamed Rice Cake)",
            aliases = listOf("idli", "steamed idli", "plain idli"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 60f,
            defaultServingLabel = "1 piece (60g)",
            caloriesPer100 = 145f,
            proteinPer100 = 4.8f,
            carbsPer100 = 29.5f,
            fatPer100 = 0.7f,
            pieceWeightG = 60f
        ),
        NutritionCatalogEntry(
            id = "ifct_idli_sambar",
            name = "Idli with Sambar",
            aliases = listOf("idli sambar", "idli with sambar", "idli chutney"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 120f,
            defaultServingLabel = "2 pieces + sambar (120g)",
            caloriesPer100 = 150f,
            proteinPer100 = 5.4f,
            carbsPer100 = 30.0f,
            fatPer100 = 1.0f,
            pieceWeightG = 60f
        ),
        NutritionCatalogEntry(
            id = "f2",
            name = "Chapati / Roti (Whole Wheat Flatbread)",
            aliases = listOf("chapati", "roti", "phulka", "wheat roti", "whole wheat chapati"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 35f,
            defaultServingLabel = "1 piece (35g)",
            caloriesPer100 = 280f,
            proteinPer100 = 9.3f,
            carbsPer100 = 53.3f,
            fatPer100 = 4.0f,
            pieceWeightG = 35f
        ),
        NutritionCatalogEntry(
            id = "f1",
            name = "Paneer / Cottage Cheese",
            aliases = listOf("paneer", "paneer tikka", "grilled paneer", "cottage cheese", "palak paneer", "paneer bhurji"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 100f,
            defaultServingLabel = "100g",
            caloriesPer100 = 265f,
            proteinPer100 = 18.0f,
            carbsPer100 = 3.0f,
            fatPer100 = 20.0f,
            pieceWeightG = 25f,
            bowlWeightG = 150f
        ),
        NutritionCatalogEntry(
            id = "f5",
            name = "Dal Tadka (Cooked Yellow Lentils)",
            aliases = listOf("dal", "dal tadka", "dal fry", "yellow dal", "toor dal", "moong dal", "lentils"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 150f,
            defaultServingLabel = "1 bowl (150g)",
            caloriesPer100 = 105f,
            proteinPer100 = 6.0f,
            carbsPer100 = 16.0f,
            fatPer100 = 2.3f,
            cupWeightG = 180f,
            bowlWeightG = 150f
        ),
        NutritionCatalogEntry(
            id = "ifct_sambar",
            name = "Sambar (South Indian Lentil Stew)",
            aliases = listOf("sambar"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 150f,
            defaultServingLabel = "1 bowl (150g)",
            caloriesPer100 = 68f,
            proteinPer100 = 3.2f,
            carbsPer100 = 10.5f,
            fatPer100 = 1.5f,
            cupWeightG = 180f,
            bowlWeightG = 150f
        ),
        NutritionCatalogEntry(
            id = "f6",
            name = "Steamed Basmati Rice",
            aliases = listOf("rice", "cooked rice", "white rice", "steamed rice", "basmati rice", "brown rice"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 150f,
            defaultServingLabel = "1 bowl (150g)",
            caloriesPer100 = 130f,
            proteinPer100 = 2.7f,
            carbsPer100 = 28.7f,
            fatPer100 = 0.3f,
            cupWeightG = 160f,
            bowlWeightG = 150f,
            plateWeightG = 250f
        ),
        NutritionCatalogEntry(
            id = "f9",
            name = "Masala Dosa",
            aliases = listOf("masala dosa", "dosa", "plain dosa", "rava dosa"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 150f,
            defaultServingLabel = "1 dosa (150g)",
            caloriesPer100 = 213f,
            proteinPer100 = 4.0f,
            carbsPer100 = 32.0f,
            fatPer100 = 7.3f,
            pieceWeightG = 150f
        ),
        NutritionCatalogEntry(
            id = "ifct_plain_dosa",
            name = "Plain Dosa",
            aliases = listOf("plain dosa", "sada dosa"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 90f,
            defaultServingLabel = "1 piece (90g)",
            caloriesPer100 = 150f,
            proteinPer100 = 3.9f,
            carbsPer100 = 25.5f,
            fatPer100 = 3.9f,
            pieceWeightG = 90f
        ),
        NutritionCatalogEntry(
            id = "ifct_paratha",
            name = "Aloo Paratha / Wheat Paratha",
            aliases = listOf("paratha", "aloo paratha", "plain paratha", "gobi paratha"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 80f,
            defaultServingLabel = "1 piece (80g)",
            caloriesPer100 = 310f,
            proteinPer100 = 6.8f,
            carbsPer100 = 45.0f,
            fatPer100 = 11.5f,
            pieceWeightG = 80f
        ),
        NutritionCatalogEntry(
            id = "ifct_poha",
            name = "Poha (Flattened Rice)",
            aliases = listOf("poha", "kanda poha", "vegetable poha"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 150f,
            defaultServingLabel = "1 bowl (150g)",
            caloriesPer100 = 145f,
            proteinPer100 = 3.0f,
            carbsPer100 = 26.5f,
            fatPer100 = 2.8f,
            bowlWeightG = 150f,
            cupWeightG = 140f
        ),
        NutritionCatalogEntry(
            id = "ifct_upma",
            name = "Rava Upma",
            aliases = listOf("upma", "rava upma", "suji upma"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 150f,
            defaultServingLabel = "1 bowl (150g)",
            caloriesPer100 = 132f,
            proteinPer100 = 3.2f,
            carbsPer100 = 21.5f,
            fatPer100 = 3.6f,
            bowlWeightG = 150f,
            cupWeightG = 150f
        ),
        NutritionCatalogEntry(
            id = "ifct_pongal",
            name = "Ven Pongal",
            aliases = listOf("pongal", "ven pongal", "khara pongal"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 180f,
            defaultServingLabel = "1 bowl (180g)",
            caloriesPer100 = 165f,
            proteinPer100 = 4.2f,
            carbsPer100 = 22.0f,
            fatPer100 = 6.5f,
            bowlWeightG = 180f
        ),
        NutritionCatalogEntry(
            id = "ifct_vada",
            name = "Medu Vada",
            aliases = listOf("vada", "medu vada"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 45f,
            defaultServingLabel = "1 piece (45g)",
            caloriesPer100 = 295f,
            proteinPer100 = 8.5f,
            carbsPer100 = 31.0f,
            fatPer100 = 15.0f,
            pieceWeightG = 45f
        ),
        NutritionCatalogEntry(
            id = "f11",
            name = "Moong Dal Chilla (Lentil Pancake)",
            aliases = listOf("moong dal chilla", "chilla", "cheela", "pesarattu"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 80f,
            defaultServingLabel = "1 piece (80g)",
            caloriesPer100 = 162.5f,
            proteinPer100 = 10.0f,
            carbsPer100 = 22.5f,
            fatPer100 = 3.75f,
            pieceWeightG = 80f
        ),
        NutritionCatalogEntry(
            id = "f12",
            name = "Chana Masala (Chickpea Curry)",
            aliases = listOf("chana masala", "chana", "chole", "chickpea curry", "sundal"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 150f,
            defaultServingLabel = "1 bowl (150g)",
            caloriesPer100 = 140f,
            proteinPer100 = 6.0f,
            carbsPer100 = 21.3f,
            fatPer100 = 3.3f,
            bowlWeightG = 150f
        ),
        NutritionCatalogEntry(
            id = "ifct_rajma",
            name = "Rajma Masala (Kidney Bean Curry)",
            aliases = listOf("rajma", "rajma masala", "kidney bean curry"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 160f,
            defaultServingLabel = "1 bowl (160g)",
            caloriesPer100 = 135f,
            proteinPer100 = 6.5f,
            carbsPer100 = 20.0f,
            fatPer100 = 3.0f,
            bowlWeightG = 160f
        ),
        NutritionCatalogEntry(
            id = "ifct_curd",
            name = "Curd / Dahi (Fresh Plain Yogurt)",
            aliases = listOf("curd", "plain curd", "homemade curd"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 150f,
            defaultServingLabel = "1 cup (150g)",
            caloriesPer100 = 60f,
            proteinPer100 = 3.5f,
            carbsPer100 = 4.7f,
            fatPer100 = 3.2f,
            cupWeightG = 150f,
            bowlWeightG = 150f
        ),
        NutritionCatalogEntry(
            id = "ifct_buttermilk",
            name = "Buttermilk / Chaas",
            aliases = listOf("buttermilk", "mor", "neer mor"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 200f,
            defaultServingLabel = "1 glass (200ml)",
            caloriesPer100 = 22f,
            proteinPer100 = 1.1f,
            carbsPer100 = 2.2f,
            fatPer100 = 0.9f,
            cupWeightG = 200f,
            isLiquidMl = true
        ),
        NutritionCatalogEntry(
            id = "f3",
            name = "Chicken Breast Curry (Home Cooked)",
            aliases = listOf("chicken curry", "chicken gravy", "butter chicken", "chicken masala", "chicken korma", "chicken breast curry"),
            source = NutritionSource.IFCT,
            category = FoodCategory.NON_VEG,
            defaultServingWeightG = 150f,
            defaultServingLabel = "1 bowl (150g)",
            caloriesPer100 = 146.7f,
            proteinPer100 = 18.7f,
            carbsPer100 = 2.7f,
            fatPer100 = 6.7f,
            bowlWeightG = 200f
        ),
        NutritionCatalogEntry(
            id = "ifct_biryani",
            name = "Chicken Biryani",
            aliases = listOf("biryani", "chicken biryani", "mutton biryani", "egg biryani", "veg biryani"),
            source = NutritionSource.IFCT,
            category = FoodCategory.NON_VEG,
            defaultServingWeightG = 280f,
            defaultServingLabel = "1 plate (280g)",
            caloriesPer100 = 178f,
            proteinPer100 = 8.6f,
            carbsPer100 = 20.7f,
            fatPer100 = 6.4f,
            plateWeightG = 280f,
            bowlWeightG = 220f
        ),
        NutritionCatalogEntry(
            id = "ifct_mutton",
            name = "Mutton Curry / Gravy",
            aliases = listOf("mutton", "mutton curry", "mutton gravy", "lamb curry", "goat curry"),
            source = NutritionSource.IFCT,
            category = FoodCategory.NON_VEG,
            defaultServingWeightG = 200f,
            defaultServingLabel = "1 bowl (200g)",
            caloriesPer100 = 180f,
            proteinPer100 = 12.5f,
            carbsPer100 = 4.0f,
            fatPer100 = 12.5f,
            bowlWeightG = 200f
        ),
        NutritionCatalogEntry(
            id = "f4",
            name = "Egg Bhurji (Scrambled Eggs with Spices)",
            aliases = listOf("egg bhurji", "scrambled egg"),
            source = NutritionSource.IFCT,
            category = FoodCategory.EGG,
            defaultServingWeightG = 100f,
            defaultServingLabel = "2 eggs (100g)",
            caloriesPer100 = 170f,
            proteinPer100 = 13.0f,
            carbsPer100 = 2.5f,
            fatPer100 = 12.0f,
            bowlWeightG = 100f
        ),
        NutritionCatalogEntry(
            id = "ifct_ragi",
            name = "Ragi Mudde / Ragi Malt",
            aliases = listOf("ragi", "ragi mudde", "ragi malt", "finger millet", "nachni"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 150f,
            defaultServingLabel = "1 serving (150g)",
            caloriesPer100 = 118f,
            proteinPer100 = 2.6f,
            carbsPer100 = 25.0f,
            fatPer100 = 0.6f,
            bowlWeightG = 150f
        ),
        NutritionCatalogEntry(
            id = "ifct_chai",
            name = "Milk Tea / Filter Coffee",
            aliases = listOf("chai", "tea", "milk tea", "coffee", "filter coffee", "milk coffee", "cappuccino", "latte"),
            source = NutritionSource.IFCT,
            category = FoodCategory.VEG,
            defaultServingWeightG = 180f,
            defaultServingLabel = "1 cup (180ml)",
            caloriesPer100 = 42f,
            proteinPer100 = 1.4f,
            carbsPer100 = 5.0f,
            fatPer100 = 1.7f,
            cupWeightG = 180f,
            isLiquidMl = true
        )
    )

    internal val USDA_CATALOG: List<NutritionCatalogEntry> = listOf(
        NutritionCatalogEntry(
            id = "usda_chicken_breast",
            name = "Chicken Breast (Grilled / Boiled)",
            aliases = listOf("chicken breast", "chicken fillet", "grilled chicken", "boiled chicken", "chicken", "chicken tikka"),
            source = NutritionSource.USDA,
            category = FoodCategory.NON_VEG,
            defaultServingWeightG = 150f,
            defaultServingLabel = "150g serving",
            caloriesPer100 = 165f,
            proteinPer100 = 31.0f,
            carbsPer100 = 0.0f,
            fatPer100 = 3.6f,
            pieceWeightG = 150f
        ),
        NutritionCatalogEntry(
            id = "usda_boiled_egg",
            name = "Whole Egg (Boiled)",
            aliases = listOf("egg", "boiled egg", "whole egg", "egg boiled"),
            source = NutritionSource.USDA,
            category = FoodCategory.EGG,
            defaultServingWeightG = 50f,
            defaultServingLabel = "1 egg (50g)",
            caloriesPer100 = 155f,
            proteinPer100 = 12.6f,
            carbsPer100 = 1.2f,
            fatPer100 = 10.6f,
            pieceWeightG = 50f
        ),
        NutritionCatalogEntry(
            id = "usda_egg_white",
            name = "Egg White (Boiled / Cooked)",
            aliases = listOf("egg white", "boiled egg white"),
            source = NutritionSource.USDA,
            category = FoodCategory.EGG,
            defaultServingWeightG = 33f,
            defaultServingLabel = "1 white (33g)",
            caloriesPer100 = 52f,
            proteinPer100 = 11.0f,
            carbsPer100 = 0.7f,
            fatPer100 = 0.2f,
            pieceWeightG = 33f
        ),
        NutritionCatalogEntry(
            id = "f8",
            name = "Whey Protein Scoop in Water",
            aliases = listOf("whey", "whey protein", "protein shake", "protein powder"),
            source = NutritionSource.USDA,
            category = FoodCategory.VEG,
            defaultServingWeightG = 30f,
            defaultServingLabel = "1 scoop (30g)",
            caloriesPer100 = 400f,
            proteinPer100 = 80.0f,
            carbsPer100 = 10.0f,
            fatPer100 = 5.0f,
            scoopWeightG = 30f
        ),
        NutritionCatalogEntry(
            id = "f7",
            name = "Greek Yogurt (Hung Curd)",
            aliases = listOf("greek yogurt", "hung curd"),
            source = NutritionSource.USDA,
            category = FoodCategory.VEG,
            defaultServingWeightG = 100f,
            defaultServingLabel = "100g (1 cup)",
            caloriesPer100 = 95f,
            proteinPer100 = 10.0f,
            carbsPer100 = 4.5f,
            fatPer100 = 4.0f,
            cupWeightG = 150f,
            bowlWeightG = 150f
        ),
        NutritionCatalogEntry(
            id = "usda_oats",
            name = "Rolled Oats / Oatmeal",
            aliases = listOf("oats", "oatmeal", "rolled oats", "quaker oats"),
            source = NutritionSource.USDA,
            category = FoodCategory.VEGAN,
            defaultServingWeightG = 40f,
            defaultServingLabel = "1 serving (40g dry)",
            caloriesPer100 = 389f,
            proteinPer100 = 13.7f,
            carbsPer100 = 66.3f,
            fatPer100 = 6.9f,
            cupWeightG = 80f,
            bowlWeightG = 50f
        ),
        NutritionCatalogEntry(
            id = "usda_bread",
            name = "Whole Wheat Bread / Toast",
            aliases = listOf("bread", "toast", "brown bread", "white bread", "wheat bread"),
            source = NutritionSource.USDA,
            category = FoodCategory.VEG,
            defaultServingWeightG = 28f,
            defaultServingLabel = "1 slice (28g)",
            caloriesPer100 = 265f,
            proteinPer100 = 9.0f,
            carbsPer100 = 49.0f,
            fatPer100 = 3.2f,
            pieceWeightG = 28f
        ),
        NutritionCatalogEntry(
            id = "usda_banana",
            name = "Banana (Fresh)",
            aliases = listOf("banana", "kela"),
            source = NutritionSource.USDA,
            category = FoodCategory.VEGAN,
            defaultServingWeightG = 118f,
            defaultServingLabel = "1 medium (118g)",
            caloriesPer100 = 89f,
            proteinPer100 = 1.1f,
            carbsPer100 = 22.8f,
            fatPer100 = 0.3f,
            pieceWeightG = 118f
        ),
        NutritionCatalogEntry(
            id = "usda_apple",
            name = "Apple (Fresh)",
            aliases = listOf("apple"),
            source = NutritionSource.USDA,
            category = FoodCategory.VEGAN,
            defaultServingWeightG = 180f,
            defaultServingLabel = "1 medium (180g)",
            caloriesPer100 = 52f,
            proteinPer100 = 0.3f,
            carbsPer100 = 13.8f,
            fatPer100 = 0.2f,
            pieceWeightG = 180f
        ),
        NutritionCatalogEntry(
            id = "usda_fish",
            name = "Grilled Fish / Salmon Fillet",
            aliases = listOf("fish", "salmon", "tuna", "grilled fish", "pomfret", "rohu", "tilapia"),
            source = NutritionSource.USDA,
            category = FoodCategory.NON_VEG,
            defaultServingWeightG = 150f,
            defaultServingLabel = "150g fillet",
            caloriesPer100 = 160f,
            proteinPer100 = 20.0f,
            carbsPer100 = 0.0f,
            fatPer100 = 8.5f,
            pieceWeightG = 150f
        ),
        NutritionCatalogEntry(
            id = "usda_milk",
            name = "Milk (Whole / Toned)",
            aliases = listOf("milk", "cow milk", "toned milk", "skim milk", "skimmed milk"),
            source = NutritionSource.USDA,
            category = FoodCategory.VEG,
            defaultServingWeightG = 200f,
            defaultServingLabel = "1 cup (200ml)",
            caloriesPer100 = 65f,
            proteinPer100 = 3.3f,
            carbsPer100 = 4.8f,
            fatPer100 = 3.6f,
            cupWeightG = 200f,
            isLiquidMl = true
        ),
        NutritionCatalogEntry(
            id = "usda_almonds",
            name = "Almonds / Mixed Nuts",
            aliases = listOf("almonds", "walnuts", "peanuts", "nuts", "peanut butter"),
            source = NutritionSource.USDA,
            category = FoodCategory.VEGAN,
            defaultServingWeightG = 28f,
            defaultServingLabel = "28g serving",
            caloriesPer100 = 579f,
            proteinPer100 = 21.2f,
            carbsPer100 = 21.6f,
            fatPer100 = 49.9f
        ),
        NutritionCatalogEntry(
            id = "usda_chips",
            name = "Potato Chips / Snack Crisps",
            aliases = listOf("chips", "potato chips", "crisps", "wafers", "namkeen", "fries", "french fries", "lays"),
            source = NutritionSource.USDA,
            category = FoodCategory.VEGAN,
            defaultServingWeightG = 30f,
            defaultServingLabel = "30g pack",
            caloriesPer100 = 536f,
            proteinPer100 = 6.0f,
            carbsPer100 = 53.0f,
            fatPer100 = 35.0f
        ),
        NutritionCatalogEntry(
            id = "usda_black_coffee",
            name = "Black Coffee / Espresso",
            aliases = listOf("black coffee", "espresso", "americano"),
            source = NutritionSource.USDA,
            category = FoodCategory.VEGAN,
            defaultServingWeightG = 200f,
            defaultServingLabel = "1 cup (200ml)",
            caloriesPer100 = 2f,
            proteinPer100 = 0.1f,
            carbsPer100 = 0.0f,
            fatPer100 = 0.0f,
            cupWeightG = 200f,
            isLiquidMl = true
        ),
        NutritionCatalogEntry(
            id = "usda_creatine",
            name = "Creatine Monohydrate",
            aliases = listOf("creatine", "creatine monohydrate"),
            source = NutritionSource.USDA,
            category = FoodCategory.VEGAN,
            defaultServingWeightG = 5f,
            defaultServingLabel = "1 scoop (5g)",
            caloriesPer100 = 0f,
            proteinPer100 = 0.0f,
            carbsPer100 = 0.0f,
            fatPer100 = 0.0f,
            scoopWeightG = 5f
        ),
        NutritionCatalogEntry(
            id = "usda_sweet_potato",
            name = "Sweet Potato (Boiled / Baked)",
            aliases = listOf("sweet potato", "shakarkandi"),
            source = NutritionSource.USDA,
            category = FoodCategory.VEGAN,
            defaultServingWeightG = 150f,
            defaultServingLabel = "150g medium",
            caloriesPer100 = 86f,
            proteinPer100 = 1.6f,
            carbsPer100 = 20.1f,
            fatPer100 = 0.1f
        ),
        NutritionCatalogEntry(
            id = "usda_tofu",
            name = "Firm Tofu",
            aliases = listOf("tofu", "soya tofu"),
            source = NutritionSource.USDA,
            category = FoodCategory.VEGAN,
            defaultServingWeightG = 100f,
            defaultServingLabel = "100g",
            caloriesPer100 = 144f,
            proteinPer100 = 15.8f,
            carbsPer100 = 2.8f,
            fatPer100 = 8.7f
        )
    )

    private val ALL_CATALOG_ENTRIES: List<NutritionCatalogEntry> = IFCT_CATALOG + USDA_CATALOG

    fun defaultCatalogFoodItems(): List<FoodItem> =
        ALL_CATALOG_ENTRIES.map { it.toFoodItem() }

    /**
     * Normalizes food query strings: lowercase, trims punctuation, resolves common
     * Indian/USDA spelling aliases (e.g., "idly" -> "idli", "chapathi" -> "chapati").
     */
    fun normalizeFoodText(raw: String): String {
        val cleaned = raw.lowercase()
            .replace(Regex("[^a-z0-9.\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isEmpty()) return ""
        return cleaned.split(" ")
            .filter { it.isNotBlank() }
            .joinToString(" ") { token -> SPELLING_ALIASES[token] ?: token }
    }

    /**
     * Parses prefix/suffix quantity and unit tokens cleanly from user input.
     * Examples: "2 idly", "150g paneer", "chapathi 3", "1.5 cups dal".
     */
    fun parseFoodQuery(rawInput: String): ParsedFoodQuery {
        val cleaned = rawInput
            .replace(Regex("[^a-zA-Z0-9.\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (cleaned.isEmpty()) {
            return ParsedFoodQuery(
                quantity = 1f,
                unit = PortionUnit.NONE,
                rawUnitToken = "",
                foodNameRaw = "",
                normalizedFoodName = "",
                normalizedTokens = emptyList()
            )
        }

        val prefixPattern = Regex(
            """^\s*(\d+(?:\.\d+)?)\s*(?:([a-zA-Z]+)\s+(?:of\s+)?(.+)|(.+))$"""
        )
        val suffixPattern = Regex(
            """^(.+?)\s+(\d+(?:\.\d+)?)\s*([a-zA-Z]*)$"""
        )

        var parsedQty = 1f
        var unit = PortionUnit.NONE
        var rawUnit = ""
        var foodRaw = cleaned

        val prefixMatch = prefixPattern.matchEntire(cleaned)
        val suffixMatch = suffixPattern.matchEntire(cleaned)

        if (prefixMatch != null) {
            val qtyCandidate = prefixMatch.groupValues[1].toFloatOrNull()
            val unitWithRest = prefixMatch.groupValues[2].lowercase()
            val restAfterUnit = prefixMatch.groupValues[3].trim()
            val directRest = prefixMatch.groupValues[4].trim()
            val chosenFood = if (unitWithRest.isNotEmpty() && restAfterUnit.isNotEmpty()) {
                val mappedUnit = UNIT_TOKEN_MAP[unitWithRest]
                if (mappedUnit != null) {
                    unit = mappedUnit
                    rawUnit = unitWithRest
                    restAfterUnit
                } else {
                    "$unitWithRest $restAfterUnit".trim()
                }
            } else {
                directRest
            }
            if (chosenFood.isNotEmpty()) {
                foodRaw = chosenFood
                parsedQty = if (qtyCandidate != null && qtyCandidate.isFinite() && qtyCandidate > 0f) {
                    qtyCandidate
                } else {
                    1f
                }
            }
        } else if (suffixMatch != null) {
            val head = suffixMatch.groupValues[1].trim()
            val qtyCandidate = suffixMatch.groupValues[2].toFloatOrNull()
            val maybeUnitToken = suffixMatch.groupValues[3].lowercase()
            if (head.isNotEmpty()) {
                val mappedUnit = UNIT_TOKEN_MAP[maybeUnitToken]
                if (mappedUnit != null || maybeUnitToken.isEmpty()) {
                    parsedQty = if (qtyCandidate != null && qtyCandidate.isFinite() && qtyCandidate > 0f) {
                        qtyCandidate
                    } else {
                        1f
                    }
                    unit = mappedUnit ?: PortionUnit.NONE
                    rawUnit = maybeUnitToken
                    foodRaw = head
                }
            }
        } else {
            // Pure number only (no food name)
            val onlyNumber = cleaned.toFloatOrNull()
            if (onlyNumber != null && onlyNumber.isFinite() && onlyNumber > 0f) {
                parsedQty = onlyNumber
                foodRaw = ""
            }
        }

        val safeQty = parsedQty.coerceIn(0.05f, 5000f)
        val normName = normalizeFoodText(foodRaw)
        val tokens = normName.split(" ").filter { it.isNotBlank() }

        return ParsedFoodQuery(
            quantity = safeQty,
            unit = unit,
            rawUnitToken = rawUnit,
            foodNameRaw = foodRaw,
            normalizedFoodName = normName,
            normalizedTokens = tokens
        )
    }

    fun inferSource(name: String, isCustom: Boolean = false, explicitSource: String? = null): String {
        val cleanExplicit = explicitSource?.trim()?.uppercase().orEmpty()
        if (cleanExplicit == NutritionSource.IFCT || cleanExplicit == NutritionSource.USDA || cleanExplicit == NutritionSource.CUSTOM) {
            return cleanExplicit
        }
        if (isCustom) return NutritionSource.CUSTOM
        val norm = normalizeFoodText(name)
        val matched = ALL_CATALOG_ENTRIES.firstOrNull { entry ->
            normalizeFoodText(entry.name) == norm || entry.aliases.any { normalizeFoodText(it) == norm }
        }
        if (matched != null) return matched.source
        return if (IFCT_CATALOG.any { entry ->
                val n = normalizeFoodText(entry.name)
                n.contains(norm) || entry.aliases.any { norm.contains(normalizeFoodText(it)) }
            }
        ) {
            NutritionSource.IFCT
        } else {
            NutritionSource.USDA
        }
    }

    fun scoreCandidate(
        parsedQuery: ParsedFoodQuery,
        candidateName: String,
        aliases: List<String>,
        source: String,
        isCustom: Boolean = false
    ): Int {
        val q = parsedQuery.normalizedFoodName
        if (q.isEmpty()) return 1

        val normName = normalizeFoodText(candidateName)
        val normAliases = aliases.map { normalizeFoodText(it) }.filter { it.isNotEmpty() }
        val sourcePriorityBonus = when {
            isCustom -> 35
            source == NutritionSource.IFCT -> 90
            source == NutritionSource.USDA -> 15
            else -> 0
        }

        // Tier 1: Exact name or exact alias match
        if (normName == q || normAliases.any { it == q }) {
            return 1000 + sourcePriorityBonus
        }

        // Tier 2: Starts-with name or whole-word boundary alias match
        if (normName.startsWith("$q ") || normAliases.any { it.startsWith("$q ") || q.contains(it) && it.length >= 4 }) {
            return 780 + sourcePriorityBonus
        }

        val queryTokens = parsedQuery.normalizedTokens
        val candidateTokens = (normName.split(" ") + normAliases.flatMap { it.split(" ") }).toSet()

        // Tier 3: All query tokens present in candidate
        if (queryTokens.isNotEmpty() && queryTokens.all { qt -> candidateTokens.any { ct -> ct == qt || ct.startsWith(qt) } }) {
            return 560 + (queryTokens.size * 20) + sourcePriorityBonus
        }

        // Tier 4: Partial token overlap / substring match
        val overlapCount = queryTokens.count { qt ->
            qt.length >= 2 && candidateTokens.any { ct -> ct.contains(qt) || qt.contains(ct) }
        }
        if (overlapCount > 0 || normName.contains(q) || normAliases.any { it.contains(q) }) {
            return 220 + (overlapCount * 55) + sourcePriorityBonus
        }

        return 0
    }

    fun scaleFoodItemForQuery(
        foodItem: FoodItem,
        parsedQuery: ParsedFoodQuery
    ): ScaledNutritionResult {
        val catalogEntry = ALL_CATALOG_ENTRIES.firstOrNull {
            it.id == foodItem.id || normalizeFoodText(it.name) == normalizeFoodText(foodItem.name)
        }
        if (catalogEntry != null && parsedQuery.normalizedFoodName.isNotEmpty()) {
            return scaleCatalogEntry(catalogEntry, parsedQuery, foodItem)
        }

        val referenceWeight = resolveReferenceWeightGrams(foodItem)
        val requestedWeight = when (parsedQuery.unit) {
            PortionUnit.GRAM -> parsedQuery.quantity
            PortionUnit.KILOGRAM -> parsedQuery.quantity * 1000f
            PortionUnit.ML -> parsedQuery.quantity
            PortionUnit.LITER -> parsedQuery.quantity * 1000f
            PortionUnit.CUP -> parsedQuery.quantity * (catalogEntry?.cupWeightG ?: 160f)
            PortionUnit.BOWL -> parsedQuery.quantity * (catalogEntry?.bowlWeightG ?: 150f)
            PortionUnit.PLATE -> parsedQuery.quantity * (catalogEntry?.plateWeightG ?: 280f)
            PortionUnit.PIECE, PortionUnit.SLICE -> parsedQuery.quantity * (catalogEntry?.pieceWeightG ?: referenceWeight)
            PortionUnit.SCOOP -> parsedQuery.quantity * (catalogEntry?.scoopWeightG ?: referenceWeight)
            PortionUnit.SERVING, PortionUnit.NONE -> parsedQuery.quantity * referenceWeight
        }

        val safeMultiplier = sanitizePositive(requestedWeight / sanitizePositive(referenceWeight, 100f), 1f)
            .coerceIn(0.05f, 100f)

        val cal = (sanitizeNonNegative(foodItem.calories.toFloat()) * safeMultiplier).roundToInt()
        val prot = round1(sanitizeNonNegative(foodItem.proteinGrams) * safeMultiplier)
        val carbs = round1(sanitizeNonNegative(foodItem.carbsGrams) * safeMultiplier)
        val fat = round1(sanitizeNonNegative(foodItem.fatGrams) * safeMultiplier)
        val resolvedSource = inferSource(foodItem.name, foodItem.isCustom, foodItem.source)

        val portionSummary = if (parsedQuery.unit == PortionUnit.NONE && parsedQuery.quantity == 1f) {
            foodItem.servingUnit
        } else if (parsedQuery.unit == PortionUnit.GRAM || parsedQuery.unit == PortionUnit.KILOGRAM) {
            "${requestedWeight.roundToInt()}g"
        } else if (parsedQuery.unit == PortionUnit.ML || parsedQuery.unit == PortionUnit.LITER) {
            "${requestedWeight.roundToInt()}ml"
        } else {
            val qtyStr = if (parsedQuery.quantity % 1f == 0f) parsedQuery.quantity.toInt().toString() else String.format("%.1f", parsedQuery.quantity)
            val uLabel = parsedQuery.unit.displayLabel.ifBlank { "serving" }
            "$qtyStr $uLabel (${requestedWeight.roundToInt()}g)"
        }

        return ScaledNutritionResult(
            foodItem = foodItem.copy(source = resolvedSource),
            source = resolvedSource,
            servingMultiplier = round1(safeMultiplier).coerceAtLeast(0.1f),
            portionWeightGrams = requestedWeight,
            portionSummary = portionSummary,
            calories = cal,
            proteinGrams = prot,
            carbsGrams = carbs,
            fatGrams = fat
        )
    }

    private fun scaleCatalogEntry(
        entry: NutritionCatalogEntry,
        parsedQuery: ParsedFoodQuery,
        baseItem: FoodItem = entry.toFoodItem()
    ): ScaledNutritionResult {
        val defaultWeight = sanitizePositive(entry.defaultServingWeightG, 100f)
        val requestedWeight = when (parsedQuery.unit) {
            PortionUnit.GRAM -> parsedQuery.quantity
            PortionUnit.KILOGRAM -> parsedQuery.quantity * 1000f
            PortionUnit.ML -> parsedQuery.quantity
            PortionUnit.LITER -> parsedQuery.quantity * 1000f
            PortionUnit.CUP -> parsedQuery.quantity * (entry.cupWeightG ?: if (entry.isLiquidMl) 200f else 150f)
            PortionUnit.BOWL -> parsedQuery.quantity * (entry.bowlWeightG ?: 150f)
            PortionUnit.PLATE -> parsedQuery.quantity * (entry.plateWeightG ?: 280f)
            PortionUnit.PIECE, PortionUnit.SLICE -> parsedQuery.quantity * (entry.pieceWeightG ?: defaultWeight)
            PortionUnit.SCOOP -> parsedQuery.quantity * (entry.scoopWeightG ?: defaultWeight)
            PortionUnit.SERVING, PortionUnit.NONE -> parsedQuery.quantity * defaultWeight
        }.coerceAtLeast(1f)

        val scaleFrom100 = requestedWeight / 100f
        val servingMult = sanitizePositive(requestedWeight / defaultWeight, 1f).coerceIn(0.05f, 100f)
        val cal = (sanitizeNonNegative(entry.caloriesPer100) * scaleFrom100).roundToInt()
        val prot = round1(sanitizeNonNegative(entry.proteinPer100) * scaleFrom100)
        val carbs = round1(sanitizeNonNegative(entry.carbsPer100) * scaleFrom100)
        val fat = round1(sanitizeNonNegative(entry.fatPer100) * scaleFrom100)

        val unitSuffix = if (entry.isLiquidMl) "ml" else "g"
        val portionSummary = when {
            parsedQuery.unit == PortionUnit.NONE && parsedQuery.quantity == 1f -> entry.defaultServingLabel
            parsedQuery.unit == PortionUnit.GRAM || parsedQuery.unit == PortionUnit.KILOGRAM -> "${requestedWeight.roundToInt()}g"
            parsedQuery.unit == PortionUnit.ML || parsedQuery.unit == PortionUnit.LITER -> "${requestedWeight.roundToInt()}ml"
            else -> {
                val qtyStr = if (parsedQuery.quantity % 1f == 0f) parsedQuery.quantity.toInt().toString() else String.format("%.1f", parsedQuery.quantity)
                val uLabel = parsedQuery.unit.displayLabel.ifBlank { if (entry.pieceWeightG != null) "piece" else "serving" }
                "$qtyStr $uLabel (${requestedWeight.roundToInt()}$unitSuffix)"
            }
        }

        return ScaledNutritionResult(
            foodItem = baseItem.copy(source = entry.source),
            source = entry.source,
            servingMultiplier = round1(servingMult).coerceAtLeast(0.1f),
            portionWeightGrams = requestedWeight,
            portionSummary = portionSummary,
            calories = cal,
            proteinGrams = prot,
            carbsGrams = carbs,
            fatGrams = fat
        )
    }

    fun searchAndRankFoods(
        rawQuery: String,
        availableFoods: List<FoodItem>
    ): List<RankedFoodMatch> {
        val parsed = parseFoodQuery(rawQuery)
        val mergedCatalog = mergeWithDefaultCatalog(availableFoods)

        val catalogByNormName = ALL_CATALOG_ENTRIES.associateBy { normalizeFoodText(it.name) }

        val scored = mergedCatalog.mapNotNull { food ->
            val resolvedSource = inferSource(food.name, food.isCustom, food.source)
            val catalogEntry = ALL_CATALOG_ENTRIES.firstOrNull {
                it.id == food.id || normalizeFoodText(it.name) == normalizeFoodText(food.name)
            } ?: catalogByNormName[normalizeFoodText(food.name)]

            val aliases = catalogEntry?.aliases ?: emptyList()
            val score = if (parsed.normalizedFoodName.isEmpty()) {
                when {
                    food.isCustom -> 100
                    resolvedSource == NutritionSource.IFCT -> 80
                    else -> 60
                }
            } else {
                scoreCandidate(
                    parsedQuery = parsed,
                    candidateName = food.name,
                    aliases = aliases,
                    source = resolvedSource,
                    isCustom = food.isCustom
                )
            }

            if (score <= 0) return@mapNotNull null

            val scaled = scaleFoodItemForQuery(food.copy(source = resolvedSource), parsed)
            RankedFoodMatch(
                foodItem = food.copy(source = resolvedSource),
                scaled = scaled,
                score = score
            )
        }

        return scored.sortedWith(
            compareByDescending<RankedFoodMatch> { it.score }
                .thenBy { it.foodItem.name.length }
                .thenBy { it.foodItem.name }
        )
    }

    fun analyzeMultiItemMeal(rawDescription: String): MultiItemNutritionSummary {
        val normalizedSeparator = rawDescription
            .replace(Regex("\\s+(?:and|&|\\+)\\s+", RegexOption.IGNORE_CASE), ",")
            .replace("+", ",")
            .replace("\n", ",")
        val tokens = normalizedSeparator.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) {
            return MultiItemNutritionSummary(0, 0f, 0f, 0f, NutritionSource.IFCT, 0, 0, "Empty meal")
        }

        var totalCal = 0
        var totalP = 0f
        var totalC = 0f
        var totalF = 0f
        var matched = 0
        val sources = linkedSetOf<String>()
        val parts = mutableListOf<String>()

        tokens.forEach { token ->
            val parsed = parseFoodQuery(token)
            val best = searchAndRankFoods(token, emptyList()).firstOrNull()
            if (best != null && best.score >= 220) {
                matched++
                totalCal += best.scaled.calories
                totalP += best.scaled.proteinGrams
                totalC += best.scaled.carbsGrams
                totalF += best.scaled.fatGrams
                sources.add(best.scaled.source)
                parts.add("${best.foodItem.name} (${best.scaled.portionSummary}) [${best.scaled.source}]")
            } else if (parsed.unit == PortionUnit.GRAM || parsed.unit == PortionUnit.KILOGRAM) {
                val grams = if (parsed.unit == PortionUnit.KILOGRAM) parsed.quantity * 1000f else parsed.quantity
                val scale = grams / 100f
                totalCal += (120f * scale).roundToInt()
                totalP += round1(5f * scale)
                totalC += round1(18f * scale)
                totalF += round1(3f * scale)
                sources.add(NutritionSource.USDA)
                parts.add("${token.trim()} (~${grams.roundToInt()}g) [USDA]")
            }
        }

        val combinedSource = when {
            sources.contains(NutritionSource.IFCT) && sources.contains(NutritionSource.USDA) -> "IFCT + USDA"
            sources.contains(NutritionSource.IFCT) -> NutritionSource.IFCT
            else -> NutritionSource.USDA
        }
        return MultiItemNutritionSummary(
            calories = totalCal,
            proteinGrams = round1(totalP),
            carbsGrams = round1(totalC),
            fatGrams = round1(totalF),
            primarySource = combinedSource,
            itemCount = tokens.size,
            matchedCount = matched,
            breakdownLabel = parts.joinToString(", ")
        )
    }

    fun mergeWithDefaultCatalog(remoteOrSaved: List<FoodItem>): List<FoodItem> {
        val byNormName = linkedMapOf<String, FoodItem>()
        remoteOrSaved.forEach { item ->
            val source = inferSource(item.name, item.isCustom, item.source)
            byNormName[normalizeFoodText(item.name)] = item.copy(source = source)
        }
        ALL_CATALOG_ENTRIES.forEach { entry ->
            val norm = normalizeFoodText(entry.name)
            if (!byNormName.containsKey(norm)) {
                byNormName[norm] = entry.toFoodItem()
            }
        }
        return byNormName.values.toList()
    }

    private fun resolveReferenceWeightGrams(foodItem: FoodItem): Float {
        if (foodItem.servingSizeAmount.isFinite() && foodItem.servingSizeAmount > 0f) {
            // If servingSizeAmount is small count (e.g. 1.0f for "1 egg (50g)"), check servingUnit for gram cue
            if (foodItem.servingSizeAmount <= 5f) {
                val match = Regex("""(\d+(?:\.\d+)?)\s*(g|ml)""", RegexOption.IGNORE_CASE).find(foodItem.servingUnit)
                if (match != null) {
                    val weight = match.groupValues[1].toFloatOrNull()
                    if (weight != null && weight.isFinite() && weight > 0f) return weight
                }
            }
            return foodItem.servingSizeAmount
        }
        val unitMatch = Regex("""(\d+(?:\.\d+)?)\s*(g|ml)""", RegexOption.IGNORE_CASE).find(foodItem.servingUnit)
        val parsed = unitMatch?.groupValues?.getOrNull(1)?.toFloatOrNull()
        return if (parsed != null && parsed.isFinite() && parsed > 0f) parsed else 100f
    }
}
