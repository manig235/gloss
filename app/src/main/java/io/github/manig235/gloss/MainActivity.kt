package io.github.manig235.gloss

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.wanted.android.wanted.design.theme.DesignSystemTheme
import io.github.manig235.gloss.ads.Ads
import io.github.manig235.gloss.books.bible.BibleBookScreen
import io.github.manig235.gloss.books.bible.BibleHomeScreen
import io.github.manig235.gloss.books.bible.BibleReaderScope
import io.github.manig235.gloss.books.bible.BibleText
import io.github.manig235.gloss.books.BookDetailScreen
import io.github.manig235.gloss.books.BookReaderScreen
import io.github.manig235.gloss.home.HomeScreen
import io.github.manig235.gloss.onboarding.OnboardingScreen
import io.github.manig235.gloss.reader.ReaderScreen
import io.github.manig235.gloss.review.ReviewScreen
import io.github.manig235.gloss.settings.SettingsScreen
import io.github.manig235.gloss.sources.ArticleLoadScreen
import io.github.manig235.gloss.sources.TextDoc
import io.github.manig235.gloss.vocab.VocabScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    /** "공유 → Gloss"로 받은 URL. NavHost가 준비되면 소비한다. */
    private val sharedUrl = mutableStateOf<String?>(null)
    /** 주소 없이 공유로 받은 글. 글 문서(sources/TextDoc)로 저장해 읽기 화면으로 연다. */
    private val sharedText = mutableStateOf<String?>(null)
    /** 다른 앱 위 뜻 창의 [로그인]: 설정 화면(ChatGPT 로그인)을 연다. */
    private val openLogin = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        receive(intent)
        // 광고 빌드만: 동의 확인 → 광고 SDK 시작(광고 없는 기본 빌드는 아무것도 하지 않는다).
        Ads.start(this)
        setContent {
            DesignSystemTheme {
                val nav = rememberNavController()
                GlossNavHost(nav)
                val url = sharedUrl.value
                LaunchedEffect(url) {
                    if (url != null && Graph.settings.onboardingDone) {
                        nav.navigate(Routes.load(url))
                        sharedUrl.value = null
                    }
                }
                val text = sharedText.value
                LaunchedEffect(text) {
                    if (text != null && Graph.settings.onboardingDone) {
                        sharedText.value = null
                        val id = withContext(Dispatchers.IO) { runCatching { TextDoc.save(text) }.getOrNull() }
                        if (id != null) nav.navigate(Routes.reader(id))
                    }
                }
                val login = openLogin.value
                LaunchedEffect(login) {
                    // 첫 실행 전이면 온보딩이 로그인까지 안내한다.
                    if (login && Graph.settings.onboardingDone) nav.navigate(Routes.SETTINGS) { launchSingleTop = true }
                    openLogin.value = false
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    /** 공유로 받은 글: 주소가 있으면 그 기사를 가져오고, 없으면 글 자체를 읽기 화면으로. 뜻 창의 [로그인]이면 설정으로. */
    private fun receive(intent: Intent?) {
        if (intent?.action == ACTION_LOGIN) {
            openLogin.value = true
            return
        }
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: return
        val url = URL.find(text)?.value
        if (url != null) sharedUrl.value = url else if (text.isNotBlank()) sharedText.value = text
    }

    companion object {
        /** 다른 앱 위 뜻 창(reader/QuickLookActivity)의 [로그인]: ChatGPT 로그인이 있는 설정 화면으로. */
        const val ACTION_LOGIN = "io.github.manig235.gloss.action.LOGIN"
        private val URL = Regex("https?://\\S+")
    }
}

@Composable
private fun GlossNavHost(nav: NavHostController) {
    val start = if (Graph.settings.onboardingDone) Routes.HOME else Routes.ONBOARDING
    NavHost(navController = nav, startDestination = start) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(onDone = {
                nav.navigate(Routes.HOME) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
            })
        }
        composable(Routes.HOME) {
            HomeScreen(
                onOpenArticle = { id -> nav.navigate(Routes.reader(id)) },
                onOpenUrl = { url -> nav.navigate(Routes.load(url)) },
                onReview = { nav.navigate(Routes.REVIEW) },
                onVocab = { nav.navigate(Routes.VOCAB) },
                onSettings = { nav.navigate(Routes.SETTINGS) },
                onOpenBook = { slug -> nav.navigate(Routes.book(slug)) },
                onReadBook = { slug -> nav.navigate(Routes.bookRead(slug)) },
                onBible = { nav.navigate(Routes.BIBLE) },
            )
        }
        composable(
            Routes.LOAD,
            arguments = listOf(navArgument("url") { type = NavType.StringType; nullable = true }),
        ) { entry ->
            val url = entry.arguments?.getString("url")
            ArticleLoadScreen(
                url = url,
                onLoaded = { id -> nav.navigate(Routes.reader(id)) { popUpTo(Routes.HOME) } },
                onBack = { nav.popBackStack() },
            )
        }
        composable(
            Routes.READER,
            arguments = listOf(navArgument("articleId") { type = NavType.LongType }),
        ) { entry ->
            ReaderScreen(articleId = entry.arguments!!.getLong("articleId"), onBack = { nav.popBackStack() })
        }
        composable(Routes.REVIEW) { ReviewScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.VOCAB) {
            VocabScreen(
                onBack = { nav.popBackStack() },
                onOpenBookAt = { slug, chapter, paragraph -> nav.navigate(Routes.bookRead(slug, chapter, paragraph)) },
                onOpenBookDetail = { slug -> nav.navigate(Routes.book(slug)) },
            )
        }
        composable(
            Routes.BOOK,
            arguments = listOf(navArgument("slug") { type = NavType.StringType }),
        ) { entry ->
            BookDetailScreen(
                slug = entry.arguments?.getString("slug").orEmpty(),
                onBack = { nav.popBackStack() },
                onRead = { slug, chapter -> nav.navigate(Routes.bookRead(slug, chapter)) },
            )
        }
        composable(
            Routes.BOOK_READ,
            arguments = listOf(
                navArgument("slug") { type = NavType.StringType },
                navArgument("chapter") { type = NavType.IntType; defaultValue = -1 },
                navArgument("para") { type = NavType.IntType; defaultValue = -1 },
            ),
        ) { entry ->
            val args = entry.arguments
            val readSlug = args?.getString("slug").orEmpty()
            // 성경이면 각주 상태·시트를 둘러 준다(각주 안 다른 구절 → 그 장을 연다).
            BibleReaderScope(readSlug, onOpen = { s, ch, p -> nav.navigate(Routes.bookRead(s, ch, p)) }) {
            BookReaderScreen(
                slug = readSlug,
                chapter = args?.getInt("chapter")?.takeIf { it >= 0 },
                paragraph = args?.getInt("para")?.takeIf { it >= 0 },
                onBack = { nav.popBackStack() },
                onToc = { slug ->
                    // 성경은 권의 장 격자, 소설은 책 상세(목차).
                    if (slug.startsWith(BibleText.SLUG_PREFIX)) {
                        // 읽기 화면을 닫고 장 격자로(뒤에 남은 읽기 화면이 다시 보일 때 읽던 위치를 덮어쓰지 않게).
                        nav.navigate(Routes.bibleBook(slug.removePrefix(BibleText.SLUG_PREFIX))) {
                            popUpTo(Routes.BOOK_READ) { inclusive = true }
                        }
                    } else nav.navigate(Routes.book(slug)) { launchSingleTop = true }
                },
            )
            }
        }
        composable(Routes.BIBLE) {
            BibleHomeScreen(
                onBack = { nav.popBackStack() },
                onOpenBook = { code -> nav.navigate(Routes.bibleBook(code)) },
                onContinue = { slug -> nav.navigate(Routes.bookRead(slug)) },
            )
        }
        composable(Routes.BIBLE_BOOK, arguments = listOf(navArgument("code") { type = NavType.StringType })) { entry ->
            BibleBookScreen(
                code = entry.arguments?.getString("code").orEmpty(),
                onBack = { nav.popBackStack() },
                onRead = { slug, chapter -> nav.navigate(Routes.bookRead(slug, chapter)) },
            )
        }
        composable(Routes.SETTINGS) { SettingsScreen(onBack = { nav.popBackStack() }, onVocab = { nav.navigate(Routes.VOCAB) }) }
    }
}
