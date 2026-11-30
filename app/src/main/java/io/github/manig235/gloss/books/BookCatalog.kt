package io.github.manig235.gloss.books

/** 난이도(서재 배지). */
enum class BookLevel(val code: Int, val label: String) {
    EASY(1, "쉬움"), MEDIUM(2, "중간"), HARD(3, "어려움");
    companion object { fun of(code: Int?) = entries.firstOrNull { it.code == code } }
}

/**
 * 서재에 보이는 Standard Ebooks 소설(앱에 하드코딩 — OPDS는 후원자 전용).
 * path = https://standardebooks.org/ebooks/ 뒤 경로. [short]는 카드 출처("Alice · 3장")에 쓰는 짧은 이름.
 */
data class CatalogBook(
    val path: String,
    val title: String,
    val short: String,
    val author: String,
    val level: BookLevel,
) {
    val pageUrl: String get() = "$BASE/$path"
    /**
     * EPUB 직접 링크. 쿼리 없이 열면 Standard Ebooks가 "받기 시작" 안내 페이지(XHTML)를 주고, 그 페이지가
     * `?source=download`로 다시 보낸다. 앱은 안내 페이지를 건너뛰고 바로 그 주소를 연다.
     */
    val epubUrl: String get() = "$BASE/$path/downloads/${path.replace('/', '_')}.epub?source=download"

    companion object { const val BASE = "https://standardebooks.org/ebooks" }
}

object BookCatalog {
    /** 서재 43권(쉬움 → 중간 → 어려움, 같은 작가·후속편은 붙여서). */
    val launch: List<CatalogBook> = listOf(
        CatalogBook("a-a-milne/winnie-the-pooh", "Winnie-the-Pooh", "Pooh", "A. A. Milne", BookLevel.EASY),
        CatalogBook("a-a-milne/the-house-at-pooh-corner", "The House at Pooh Corner", "Pooh Corner", "A. A. Milne", BookLevel.EASY),
        CatalogBook("hugh-lofting/the-story-of-doctor-dolittle", "The Story of Doctor Dolittle", "Dolittle", "Hugh Lofting", BookLevel.EASY),
        CatalogBook("hugh-lofting/the-voyages-of-doctor-dolittle", "The Voyages of Doctor Dolittle", "Dolittle 2", "Hugh Lofting", BookLevel.EASY),
        CatalogBook("lewis-carroll/alices-adventures-in-wonderland/john-tenniel", "Alice’s Adventures in Wonderland", "Alice", "Lewis Carroll", BookLevel.EASY),
        CatalogBook("lewis-carroll/through-the-looking-glass/john-tenniel", "Through the Looking-Glass", "Looking-Glass", "Lewis Carroll", BookLevel.EASY),
        CatalogBook("l-frank-baum/the-wonderful-wizard-of-oz", "The Wonderful Wizard of Oz", "Oz", "L. Frank Baum", BookLevel.EASY),
        CatalogBook("l-frank-baum/the-marvelous-land-of-oz", "The Marvelous Land of Oz", "Land of Oz", "L. Frank Baum", BookLevel.EASY),
        CatalogBook("j-m-barrie/peter-and-wendy", "Peter and Wendy", "Peter Pan", "J. M. Barrie", BookLevel.EASY),
        CatalogBook("frances-hodgson-burnett/the-secret-garden", "The Secret Garden", "Secret Garden", "Frances Hodgson Burnett", BookLevel.EASY),
        CatalogBook("frances-hodgson-burnett/a-little-princess", "A Little Princess", "Little Princess", "Frances Hodgson Burnett", BookLevel.EASY),
        CatalogBook("e-nesbit/the-railway-children", "The Railway Children", "Railway Children", "E. Nesbit", BookLevel.EASY),
        CatalogBook("agatha-christie/the-mysterious-affair-at-styles", "The Mysterious Affair at Styles", "Styles", "Agatha Christie", BookLevel.EASY),
        CatalogBook("agatha-christie/the-secret-adversary", "The Secret Adversary", "Secret Adversary", "Agatha Christie", BookLevel.EASY),
        CatalogBook("agatha-christie/poirot-investigates", "Poirot Investigates", "Poirot", "Agatha Christie", BookLevel.EASY),
        CatalogBook("agatha-christie/the-murder-of-roger-ackroyd", "The Murder of Roger Ackroyd", "Ackroyd", "Agatha Christie", BookLevel.EASY),
        CatalogBook("ernest-hemingway/a-farewell-to-arms", "A Farewell to Arms", "Farewell", "Ernest Hemingway", BookLevel.EASY),
        CatalogBook("ernest-hemingway/the-sun-also-rises", "The Sun Also Rises", "Sun Also Rises", "Ernest Hemingway", BookLevel.EASY),
        CatalogBook("charles-dickens/a-christmas-carol", "A Christmas Carol", "Carol", "Charles Dickens", BookLevel.MEDIUM),
        CatalogBook("arthur-conan-doyle/the-adventures-of-sherlock-holmes", "The Adventures of Sherlock Holmes", "Sherlock", "Arthur Conan Doyle", BookLevel.MEDIUM),
        CatalogBook("arthur-conan-doyle/the-memoirs-of-sherlock-holmes", "The Memoirs of Sherlock Holmes", "Memoirs", "Arthur Conan Doyle", BookLevel.MEDIUM),
        CatalogBook("arthur-conan-doyle/a-study-in-scarlet", "A Study in Scarlet", "Scarlet", "Arthur Conan Doyle", BookLevel.MEDIUM),
        CatalogBook("arthur-conan-doyle/the-hound-of-the-baskervilles", "The Hound of the Baskervilles", "Baskervilles", "Arthur Conan Doyle", BookLevel.MEDIUM),
        CatalogBook("f-scott-fitzgerald/the-great-gatsby", "The Great Gatsby", "Gatsby", "F. Scott Fitzgerald", BookLevel.MEDIUM),
        CatalogBook("f-scott-fitzgerald/short-fiction", "Fitzgerald Short Fiction", "Fitzgerald", "F. Scott Fitzgerald", BookLevel.MEDIUM),
        CatalogBook("ernest-hemingway/short-fiction", "Hemingway Short Fiction", "Hemingway", "Ernest Hemingway", BookLevel.MEDIUM),
        CatalogBook("h-g-wells/the-invisible-man", "The Invisible Man", "Invisible Man", "H. G. Wells", BookLevel.MEDIUM),
        CatalogBook("h-g-wells/the-time-machine", "The Time Machine", "Time Machine", "H. G. Wells", BookLevel.MEDIUM),
        CatalogBook("james-joyce/dubliners", "Dubliners", "Dubliners", "James Joyce", BookLevel.MEDIUM),
        CatalogBook("jules-verne/around-the-world-in-eighty-days/george-makepeace-towle", "Around the World in Eighty Days", "80 Days", "Jules Verne", BookLevel.MEDIUM),
        CatalogBook("robert-louis-stevenson/treasure-island", "Treasure Island", "Treasure Island", "Robert Louis Stevenson", BookLevel.MEDIUM),
        CatalogBook("john-buchan/the-thirty-nine-steps", "The Thirty-Nine Steps", "39 Steps", "John Buchan", BookLevel.MEDIUM),
        CatalogBook("l-m-montgomery/anne-of-green-gables", "Anne of Green Gables", "Anne", "L. M. Montgomery", BookLevel.MEDIUM),
        CatalogBook("louisa-may-alcott/little-women", "Little Women", "Little Women", "Louisa May Alcott", BookLevel.MEDIUM),
        CatalogBook("mark-twain/the-adventures-of-tom-sawyer", "The Adventures of Tom Sawyer", "Tom Sawyer", "Mark Twain", BookLevel.MEDIUM),
        CatalogBook("p-g-wodehouse/right-ho-jeeves", "Right Ho, Jeeves", "Right Ho", "P. G. Wodehouse", BookLevel.MEDIUM),
        CatalogBook("o-henry/short-fiction", "O. Henry Short Fiction", "O. Henry", "O. Henry", BookLevel.MEDIUM),
        CatalogBook("anton-chekhov/short-fiction/constance-garnett", "Chekhov Short Fiction", "Chekhov", "Anton Chekhov", BookLevel.MEDIUM),
        CatalogBook("robert-louis-stevenson/the-strange-case-of-dr-jekyll-and-mr-hyde", "The Strange Case of Dr. Jekyll and Mr. Hyde", "Jekyll", "Robert Louis Stevenson", BookLevel.HARD),
        CatalogBook("jane-austen/pride-and-prejudice", "Pride and Prejudice", "Pride", "Jane Austen", BookLevel.HARD),
        CatalogBook("charlotte-bronte/jane-eyre", "Jane Eyre", "Jane Eyre", "Charlotte Brontë", BookLevel.HARD),
        CatalogBook("mary-shelley/frankenstein", "Frankenstein", "Frankenstein", "Mary Shelley", BookLevel.HARD),
        CatalogBook("bram-stoker/dracula", "Dracula", "Dracula", "Bram Stoker", BookLevel.HARD),
    )

    /** 예비 목록(서재에 안 보임). 보이게 하려면 [launch]로 한 줄 옮긴다. */
    val reserve: List<CatalogBook> = listOf(
        CatalogBook("anna-sewell/black-beauty", "Black Beauty", "Black Beauty", "Anna Sewell", BookLevel.EASY),
        CatalogBook("jack-london/white-fang", "White Fang", "White Fang", "Jack London", BookLevel.MEDIUM),
        CatalogBook("dashiell-hammett/the-maltese-falcon", "The Maltese Falcon", "Falcon", "Dashiell Hammett", BookLevel.MEDIUM),
        CatalogBook("p-g-wodehouse/jeeves-stories", "Jeeves Stories", "Jeeves", "P. G. Wodehouse", BookLevel.MEDIUM),
        CatalogBook("g-k-chesterton/the-innocence-of-father-brown", "The Innocence of Father Brown", "Father Brown", "G. K. Chesterton", BookLevel.MEDIUM),
        CatalogBook("jerome-k-jerome/three-men-in-a-boat", "Three Men in a Boat", "Three Men", "Jerome K. Jerome", BookLevel.MEDIUM),
        CatalogBook("jack-london/the-call-of-the-wild", "The Call of the Wild", "Call of the Wild", "Jack London", BookLevel.MEDIUM),
        CatalogBook("h-g-wells/the-war-of-the-worlds", "The War of the Worlds", "War of the Worlds", "H. G. Wells", BookLevel.MEDIUM),
        CatalogBook("oscar-wilde/the-picture-of-dorian-gray", "The Picture of Dorian Gray", "Dorian Gray", "Oscar Wilde", BookLevel.HARD),
        CatalogBook("sherwood-anderson/winesburg-ohio", "Winesburg, Ohio", "Winesburg", "Sherwood Anderson", BookLevel.MEDIUM),
        CatalogBook("kenneth-grahame/the-wind-in-the-willows", "The Wind in the Willows", "Willows", "Kenneth Grahame", BookLevel.MEDIUM),
    )

    fun byPath(path: String): CatalogBook? = launch.firstOrNull { it.path == path } ?: reserve.firstOrNull { it.path == path }
}
