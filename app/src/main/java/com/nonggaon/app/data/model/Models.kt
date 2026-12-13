package com.nonggaon.app.data.model

/** 도매시장 구분 (가락/강서는 BIX5, 나머지는 aT 도매유통정보 실시간 경매) */
enum class Market(val code: String, val displayName: String) {
    GARAK("GARAK", "가락시장"),
    GANGSEO("GANGSEO", "강서시장"),
    SUWON("SUWON", "수원"),
    ANYANG("ANYANG", "안양"),
    ANSAN("ANSAN", "안산"),
    GURI("GURI", "구리"),
    INCHEON_NAMCHON("INCHEON_NAMCHON", "인천남촌"),
    INCHEON_SAMSAN("INCHEON_SAMSAN", "인천삼산"),
    SUNCHEON("SUNCHEON", "순천"),
    GWANGJU_GAKHWA("GWANGJU_GAKHWA", "광주각화"),
    GWANGJU_SEOBU("GWANGJU_SEOBU", "광주서부"),
    JEONGEUP("JEONGEUP", "정읍"),
    IKSAN("IKSAN", "익산"),
    JEONJU("JEONJU", "전주"),
    DAEJEON_OJEONG("DAEJEON_OJEONG", "대전오정"),
    DAEJEON_NOEUN("DAEJEON_NOEUN", "대전노은"),
    CHEONGJU("CHEONGJU", "청주"),
    CHEONAN("CHEONAN", "천안"),
    CHUNGJU("CHUNGJU", "충주"),
    ANDONG("ANDONG", "안동"),
    GUMI("GUMI", "구미"),
    DAEGU_BUKBU("DAEGU_BUKBU", "대구북부"),
    JINJU("JINJU", "진주"),
    CHANGWON_PALYONG("CHANGWON_PALYONG", "창원팔용"),
    CHANGWON_NAESEO("CHANGWON_NAESEO", "창원내서"),
    BUSAN_EOMGUNG("BUSAN_EOMGUNG", "부산엄궁"),
    BUSAN_BANYEO("BUSAN_BANYEO", "부산반여"),
    ULSAN("ULSAN", "울산"),
    POHANG("POHANG", "포항"),
    WONJU("WONJU", "원주"),
    CHUNCHEON("CHUNCHEON", "춘천"),
    GANGNEUNG("GANGNEUNG", "강릉"),
    SANJI("SANJI", "산지공판장");

    companion object {
        fun fromCode(code: String): Market = entries.firstOrNull { it.code == code } ?: GARAK
    }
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
