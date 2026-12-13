package com.nonggaon.app.ui.links

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nonggaon.app.R

private data class LinkItem(
    val name: String,
    val description: String,
    val url: String,
)

private data class LinkCategory(
    val title: String,
    val items: List<LinkItem>,
)

/** 본 앱이 참고한 사이트 바로가기 목록 (도매시장·청과법인 홈페이지) */
private val LINK_CATEGORIES: List<LinkCategory> = listOf(
    LinkCategory(
        title = "도매시장 유통정보 (가락·강서)",
        items = listOf(
            LinkItem(
                "유통정보 메인",
                "가락·강서·양곡시장 거래정보 통합",
                "https://www.garak.co.kr/youtong/index.do",
            ),
            LinkItem(
                "가락 품종별가격",
                "경매제 품종별 가격 추이",
                "https://www.garak.co.kr/youtong/G1000369/dashboard/auction/typePrice/1/page.do",
            ),
            LinkItem(
                "강서 품종별가격",
                "강서시장 경매제 품종별 가격",
                "https://www.garak.co.kr/youtong/G1000378/dashboard/auction/typePrice/3/page.do",
            ),
            LinkItem(
                "가락 경매현황",
                "경매·정가수의 현황",
                "https://www.garak.co.kr/youtong/G1000349/dashboard/auctionStatus/1/page.do?tabId=1",
            ),
            LinkItem(
                "종합시황 · 거래동향",
                "최근 거래동향과 시황 정보",
                "https://www.garak.co.kr/youtong/G1000394/price/main/index.do",
            ),
            LinkItem(
                "법인별가격",
                "도매법인별 품목 가격 비교",
                "https://www.garak.co.kr/youtong/G1000467/dashboard/corporatePrice.do",
            ),
            LinkItem(
                "품목별 세부 경락정보",
                "품목·산지별 세부 경락 내역",
                "https://www.garak.co.kr/youtong/G1000462/dashboard/typeDetailOrigin.do",
            ),
            LinkItem(
                "가락시장 가격지수",
                "오늘의 가격지수와 등락률",
                "https://www.garak.co.kr/youtong/G1000335/dashboard/todayPrice/page.do",
            ),
        ),
    ),
    LinkCategory(
        title = "청과법인",
        items = listOf(
            LinkItem(
                "한국청과 홈페이지",
                "가락시장 도매법인 — 당일시세·실시간경매 공개",
                "https://www.hkck.co.kr",
            ),
            LinkItem(
                "한국청과 당일시세현황",
                "품목·품종별 당일 경락가 행 단위 내역",
                "https://www.hkck.co.kr/price/today_pum.aspx",
            ),
            LinkItem(
                "한국청과 실시간정보",
                "실시간 경매 내역",
                "https://www.hkck.co.kr/price/real_list.aspx",
            ),
            LinkItem(
                "한국청과 시세검색",
                "기간별 시세 검색",
                "https://www.hkck.co.kr/price/price_srh.aspx",
            ),
            LinkItem(
                "강서청과 홈페이지",
                "강서시장 도매법인",
                "http://www.ksfresh.kr",
            ),
            LinkItem(
                "대아청과",
                "가락시장 도매법인 (검색 결과로 연결)",
                "https://search.naver.com/search.naver?query=%EB%8C%80%EC%95%84%EC%B2%AD%EA%B3%BC",
            ),
            LinkItem(
                "동아청과",
                "가락시장 도매법인 (검색 결과로 연결)",
                "https://search.naver.com/search.naver?query=%EB%8F%99%EC%95%84%EC%B2%AD%EA%B3%BC",
            ),
            LinkItem(
                "서울청과",
                "가락시장 도매법인 (검색 결과로 연결)",
                "https://search.naver.com/search.naver?query=%EC%84%9C%EC%9A%B8%EC%B2%AD%EA%B3%BC",
            ),
        ),
    ),
    LinkCategory(
        title = "기타 참고",
        items = listOf(
            LinkItem(
                "서울시농수산식품공사",
                "가락·강서·양곡시장 운영기관",
                "https://www.garak.co.kr",
            ),
            LinkItem(
                "공공데이터포털",
                "농산물 도매시장 경락가격 등 공개 데이터",
                "https://www.data.go.kr",
            ),
        ),
    ),
)

/**
 * 참고 사이트 바로가기 탭.
 * 각 항목을 누르면 기본 브라우저로 해당 사이트가 열린다.
 */
@Composable
fun LinksScreen() {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(16.dp))
        Text(
            text = "바로가기",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = "본 앱이 참고한 도매시장·청과법인 사이트",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )

        LINK_CATEGORIES.forEach { category ->
            Spacer(Modifier.height(20.dp))
            Text(
                text = category.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    category.items.forEachIndexed { index, item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(item.url)),
                                        )
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = item.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                painter = painterResource(R.drawable.ic_nav_link),
                                contentDescription = "사이트 열기",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (index < category.items.lastIndex) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(32.dp))
    }
}
