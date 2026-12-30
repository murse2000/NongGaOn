package com.nonggaon.app.data.model

/**
 * 도매시장 정보. 서버 `/api/v1/markets`가 정본이며 앱은 서버 응답을 캐시해 사용한다.
 * (앱에 전체 시장 목록을 하드코딩하지 않고, 네트워크/캐시가 없을 때만 가락·강서로 폴백)
 */
data class Market(
    val code: String,
    val displayName: String,
    /** 도매법인(청과)별 낙찰가 비교를 제공하는 시장인지 (가락·강서) */
    val hasCorporations: Boolean = false,
) {
    companion object {
        val GARAK = Market("GARAK", "가락시장", hasCorporations = true)
        val GANGSEO = Market("GANGSEO", "강서시장", hasCorporations = true)
        val FALLBACK = listOf(GARAK, GANGSEO)

        fun fromCode(code: String, markets: List<Market> = emptyList()): Market =
            markets.firstOrNull { it.code == code }
                ?: FALLBACK.firstOrNull { it.code == code }
                ?: Market(code, code)
    }
}

/** 서버 `/api/v1/markets` 응답 항목 */
data class MarketDto(
    val code: String = "",
    val name: String = "",
    val source: String = "",
    val hasCorporations: Boolean = false,
)

data class MarketsResponse(
    val markets: List<MarketDto> = emptyList(),
)

/**
 * 홈 '오늘의 경매 시세'에 표시할 시장 목록을 관심 시장 필터로 거른다.
 * - selectedCodes가 비어 있으면 전체 시장
 * - 선택한 시장이 현재 목록에 없으면(시장 개편 등) 전체로 폴백해 빈 화면을 막는다
 */
fun filterVisibleMarkets(markets: List<Market>, selectedCodes: Set<String>): List<Market> {
    if (selectedCodes.isEmpty()) return markets
    return markets.filter { it.code in selectedCodes }.ifEmpty { markets }
}

/** 앱에서 다루는 6개 품목 마스터 (서버 items 응답이 없을 때의 정적 기본값) */
data class ItemMaster(
    val itemId: String,
    val name: String,
    val unitHint: String,
)

val DEFAULT_ITEMS = listOf(
    ItemMaster("carrot", "당근", "20kg 상자"),
    ItemMaster("onion", "양파", "20kg 망"),
    ItemMaster("sweet_potato", "고구마", "10kg 상자"),
    ItemMaster("potato", "감자", "20kg 상자"),
    ItemMaster("cabbage", "양배추", "8kg 상자"),
    ItemMaster("garlic", "마늘", "5kg 망"),
    ItemMaster("strawberry", "딸기", "2kg 상자"),
    ItemMaster("mandarin", "감귤", "5kg 상자"),
    ItemMaster("cucumber", "오이", "10kg 상자"),
    ItemMaster("perilla_leaf", "깻잎", "4kg 상자"),
    ItemMaster("spinach", "시금치", "4kg 상자"),
    ItemMaster("tomato", "토마토", "5kg 상자"),
    ItemMaster("green_onion", "대파", "10kg 단"),
    ItemMaster("apple", "사과", "10kg 상자"),
)

/** 일자별 가격 1행 (서버 /prices, /summary 공용) */
data class PricePoint(
    val date: String = "",          // yyyyMMdd
    val market: String = "GARAK",
    val source: String = "",
    val itemId: String = "",
    val itemName: String = "",
    val breedName: String = "",
    val unitName: String = "",
    val unitQty: Double = 0.0,
    val gradeCode: String = "0",
    val gradeName: String = "",
    val avgPrice: Double = 0.0,
    val maxPrice: Double = 0.0,
    val lowPrice: Double = 0.0,
    val dayGap: Double = 0.0,
    val dayRate: Double = 0.0,      // 전일 지수 (100 = 전일 동일)
    val weekGap: Double = 0.0,
    val weekRate: Double = 0.0,
    val yearGap: Double = 0.0,
    val yearRate: Double = 0.0,
    /** 요약 응답 전용: 같은 기준일의 거래단위별 가격 목록 (없으면 빈 목록) */
    val units: List<PricePoint> = emptyList(),
)

/** 서버 응답 래퍼 */
data class SummaryResponse(
    val market: String = "GARAK",
    val date: String = "",
    val items: List<PricePoint> = emptyList(),
)

data class PricesResponse(
    val market: String = "GARAK",
    val itemId: String = "",
    val gradeCode: String = "0",
    val points: List<PricePoint> = emptyList(),
)

data class GradesResponse(
    val market: String = "GARAK",
    val itemId: String = "",
    val date: String = "",
    val grades: List<PricePoint> = emptyList(),
)

/** 도매법인(청과)별 기준일 가격 */
data class CorpPrice(
    val corpName: String = "",
    val avgPrice: Double = 0.0,
    val maxPrice: Double = 0.0,
    val lowPrice: Double = 0.0,
    /** 등급별 집계에서의 거래량(거래 단위 수량 합). 전체 법인별가격에서는 0 */
    val quantity: Double = 0.0,
    /** 전일 대비 (dayRate: 100=전일 동일, 0=비교 데이터 없음) */
    val dayGap: Double = 0.0,
    val dayRate: Double = 0.0,
)

/** 등급별(특·상·보통·하) 법인 가격 — 경매결과의 출하자 부여 등급 기준 */
data class CorpGrade(
    val gradeCode: String = "",
    val gradeName: String = "",
    val gradeLabel: String = "",
    val avgPrice: Double = 0.0,
    val maxPrice: Double = 0.0,
    val lowPrice: Double = 0.0,
    val quantity: Double = 0.0,
    /** 전일 평균가와 전일 대비 (dayRate: 100=전일 동일, 0=비교 데이터 없음) */
    val prevAvgPrice: Double = 0.0,
    val dayGap: Double = 0.0,
    val dayRate: Double = 0.0,
    val corporations: List<CorpPrice> = emptyList(),
)

/** 거래단위별 등급 가격 묶음 (예: "20kg" 기준 특·상·보통·하) */
data class CorpGradeUnit(
    val unitName: String = "",
    val grades: List<CorpGrade> = emptyList(),
)

/** 법인·등급·단위 가격 추이 포인트 */
data class CorpTrendPoint(
    val date: String = "",
    val avgPrice: Double = 0.0,
    val maxPrice: Double = 0.0,
    val lowPrice: Double = 0.0,
    val quantity: Double = 0.0,
)

data class CorpTrendResponse(
    val market: String = "GARAK",
    val itemId: String = "",
    /** 법인명 또는 "ALL"(등급 전체 평균 = 시장 평균) */
    val corpName: String = "ALL",
    val gradeCode: String = "",
    val gradeName: String = "",
    val unitName: String = "",
    val days: Int = 7,
    val endDate: String = "",
    val points: List<CorpTrendPoint> = emptyList(),
)

/** 낙찰 상세(산지·품종·친환경) 그룹 항목 */
data class CorpBreakdownEntry(
    val name: String = "",
    val avgPrice: Double = 0.0,
    val maxPrice: Double = 0.0,
    val lowPrice: Double = 0.0,
    val quantity: Double = 0.0,
    /** 전체 물량 중 비중(%) */
    val share: Double = 0.0,
)

data class CorpBreakdownResponse(
    val market: String = "GARAK",
    val itemId: String = "",
    val date: String = "",
    val corpName: String = "ALL",
    val gradeCode: String = "0",
    val gradeName: String = "",
    val gradeLabel: String = "",
    val unitName: String = "",
    val totalQuantity: Double = 0.0,
    val originGroups: List<CorpBreakdownEntry>? = null,
    val origins: List<CorpBreakdownEntry> = emptyList(),
    val breeds: List<CorpBreakdownEntry> = emptyList(),
    val eco: List<CorpBreakdownEntry> = emptyList(),
)

data class CorpsResponse(
    val market: String = "GARAK",
    val itemId: String = "",
    val date: String = "",
    val itemName: String = "",
    val todayAvg: Double = 0.0,
    val todayMax: Double = 0.0,
    val todayLow: Double = 0.0,
    val dayRate: Double = 0.0,
    val corporations: List<CorpPrice> = emptyList(),
    /** 등급별 법인 가격 (대표 단위 = gradeUnits 첫 번째). 경매결과가 없으면 빈 목록 */
    val grades: List<CorpGrade> = emptyList(),
    /** 거래단위별 등급 가격 목록 (거래수량 순). 비어 있으면 등급 데이터 없음 */
    val gradeUnits: List<CorpGradeUnit> = emptyList(),
    /** 등급별 집계의 대표 거래단위 (예: "20kg") */
    val gradeUnit: String = "",
    /** 등급 기준 출처 안내 */
    val gradeSource: String = "",
)

/** 전국 시장 가격 비교 (품목별) */
data class MarketCompareItem(
    val code: String = "",
    val name: String = "",
    val source: String = "",
    val avgPrice: Double = 0.0,
    val dayRate: Double = 0.0,
    val date: String = "",
)

data class MarketCompareResponse(
    val itemId: String = "",
    val itemName: String = "",
    val markets: List<MarketCompareItem> = emptyList(),
)

data class ServerMeta(
    val service: String = "",
    val version: String = "",
    val today: String = "",
    val latestTradeDate: Map<String, String> = emptyMap(),
)

data class SourceItem(
    val name: String = "",
    val url: String = "",
    val description: String = "",
)

data class CorporationItem(
    val corpId: String = "",
    val name: String = "",
    val homepageUrl: String = "",
    val note: String = "",
)

data class SourcesResponse(
    val sources: List<SourceItem> = emptyList(),
    val corporations: List<CorporationItem> = emptyList(),
)

/** 개별 낙찰 행 (한국청과 당일시세 행 단위 경락가) */
data class AuctionRow(
    val itemName: String = "",
    val breedName: String = "",
    val spec: String = "",
    val grade: String = "",
    val quantity: Double = 0.0,
    val price: Double = 0.0,
)

data class AuctionsResponse(
    val market: String = "GARAK",
    val itemId: String = "",
    val date: String = "",
    val source: String = "",
    val rows: List<AuctionRow> = emptyList(),
)

/** 품목+시장+일자 대표 시세 (홈 화면 카드용 도메인 모델) */
data class ItemDaily(
    val item: ItemMaster,
    val market: Market,
    val point: PricePoint,
    val sparkline: List<Double> = emptyList(), // 최근 평균가 추이
    val fromCache: Boolean = false,
)
