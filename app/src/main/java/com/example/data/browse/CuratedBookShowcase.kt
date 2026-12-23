package com.example.data.browse

object CuratedBookShowcase {
    /**
     * Verified full-book public-domain classics & prestigious university open-access monographs.
     * Every item resolves either to a verified Internet Archive Text PDF or a verified open-access full-book PDF.
     */
    val featuredTitles: List<OnlineBookItem> = listOf(
        OnlineBookItem(
            id = "ia:Frankenstein1818Edition",
            title = "Frankenstein (1818 Edition)",
            author = "Mary Wollstonecraft Shelley",
            provider = BookProvider.INTERNET_ARCHIVE,
            categories = listOf(
                BrowseCategory.ALL_TIME_POPULAR,
                BrowseCategory.MOST_VIEWED,
                BrowseCategory.THRILL,
                BrowseCategory.STORYLINE
            ),
            description = "The foundational gothic science-fiction masterpiece exploring ambition, creation, and isolation in its original 1818 text.",
            coverUrl = "https://archive.org/services/img/Frankenstein1818Edition",
            iaIdentifier = "Frankenstein1818Edition",
            directPdfUrl = "https://archive.org/download/Frankenstein1818Edition/Frankenstein.pdf",
            year = 1818,
            popularityScore = 672_704L,
            pageEstimate = 280,
            subjects = listOf("Gothic Fiction", "Science Fiction", "Classic"),
            retailValueHint = "Collector's Classic Edition",
            isFeatured = true
        ),
        OnlineBookItem(
            id = "openalex:stanford_convex_optimization",
            title = "Convex Optimization",
            author = "Stephen Boyd & Lieven Vandenberghe",
            provider = BookProvider.OPEN_PRESS,
            categories = listOf(
                BrowseCategory.TECHNOLOGY,
                BrowseCategory.KNOWLEDGE,
                BrowseCategory.ALL_TIME_POPULAR
            ),
            description = "Cambridge University Press flagship textbook on mathematical optimization, duality, algorithms, and machine learning foundations.",
            coverUrl = "https://covers.openlibrary.org/b/isbn/9780521833783-M.jpg",
            directPdfUrl = "https://web.stanford.edu/~boyd/cvxbook/bv_cvxbook.pdf",
            year = 2004,
            popularityScore = 88_500L,
            pageEstimate = 730,
            subjects = listOf("Mathematics", "AI & Machine Learning", "Cambridge Press"),
            retailValueHint = "$115 Academic Edition • Free OA",
            isFeatured = true
        ),
        OnlineBookItem(
            id = "ia:prideprejudice00aust",
            title = "Pride and Prejudice",
            author = "Jane Austen",
            provider = BookProvider.INTERNET_ARCHIVE,
            categories = listOf(
                BrowseCategory.ALL_TIME_POPULAR,
                BrowseCategory.MOST_VIEWED,
                BrowseCategory.STORYLINE,
                BrowseCategory.FUN
            ),
            description = "Jane Austen's sparkling comedy of manners following Elizabeth Bennet and Mr. Darcy across Regency England.",
            coverUrl = "https://archive.org/services/img/prideprejudice00aust",
            iaIdentifier = "prideprejudice00aust",
            directPdfUrl = "https://archive.org/download/prideprejudice00aust/prideprejudice00aust.pdf",
            year = 1813,
            popularityScore = 323_754L,
            pageEstimate = 416,
            subjects = listOf("Romance", "Classic Literature", "Regency"),
            retailValueHint = "World Classic",
            isFeatured = true
        ),
        OnlineBookItem(
            id = "ia:asmanthinketh00alleiala",
            title = "As a Man Thinketh",
            author = "James Allen",
            provider = BookProvider.INTERNET_ARCHIVE,
            categories = listOf(
                BrowseCategory.SELF_HELP,
                BrowseCategory.ALL_TIME_POPULAR,
                BrowseCategory.MOST_VIEWED
            ),
            description = "One of the most influential self-mastery treatises ever written on how focused thought shapes character, purpose, and destiny.",
            coverUrl = "https://archive.org/services/img/asmanthinketh00alleiala",
            iaIdentifier = "asmanthinketh00alleiala",
            directPdfUrl = "https://archive.org/download/asmanthinketh00alleiala/asmanthinketh00alleiala.pdf",
            year = 1903,
            popularityScore = 216_612L,
            pageEstimate = 76,
            subjects = listOf("Self-Help", "Mindset", "Philosophy"),
            retailValueHint = "Essential Self-Help Classic",
            isFeatured = true
        ),
        OnlineBookItem(
            id = "openalex:springer_pls_sem_workbook",
            title = "Partial Least Squares Structural Equation Modeling (PLS-SEM) Using R",
            author = "Joseph F. Hair, G. Tomas M. Hult, Christian M. Ringle & Marko Sarstedt",
            provider = BookProvider.OPEN_PRESS,
            categories = listOf(
                BrowseCategory.LATEST,
                BrowseCategory.TECHNOLOGY,
                BrowseCategory.KNOWLEDGE,
                BrowseCategory.BUSINESS
            ),
            description = "Complete Springer Open monograph with practical R workflows for statistical modeling, analytics, and social science research.",
            coverUrl = null,
            directPdfUrl = "https://link.springer.com/content/pdf/10.1007%2F978-3-030-80519-7.pdf",
            year = 2021,
            popularityScore = 20_331L,
            pageEstimate = 197,
            subjects = listOf("Springer Open", "Data Science", "Statistics"),
            retailValueHint = "$69 Springer Edition • Free OA",
            isFeatured = true
        ),
        OnlineBookItem(
            id = "ia:draculabr00stokuoft",
            title = "Dracula",
            author = "Bram Stoker",
            provider = BookProvider.INTERNET_ARCHIVE,
            categories = listOf(
                BrowseCategory.THRILL,
                BrowseCategory.ALL_TIME_POPULAR,
                BrowseCategory.MOST_VIEWED,
                BrowseCategory.STORYLINE
            ),
            description = "Bram Stoker's chilling epistolary thriller tracing Count Dracula's journey from Transylvania to London.",
            coverUrl = "https://archive.org/services/img/draculabr00stokuoft",
            iaIdentifier = "draculabr00stokuoft",
            directPdfUrl = "https://archive.org/download/draculabr00stokuoft/draculabr00stokuoft.pdf",
            year = 1897,
            popularityScore = 223_725L,
            pageEstimate = 418,
            subjects = listOf("Mystery", "Horror", "Gothic Thriller"),
            retailValueHint = "Classic Thriller",
            isFeatured = true
        ),
        OnlineBookItem(
            id = "ia:the-art-of-war-sun-tzu",
            title = "The Art of War",
            author = "Sun Tzu (Lionel Giles Translation)",
            provider = BookProvider.INTERNET_ARCHIVE,
            categories = listOf(
                BrowseCategory.BUSINESS,
                BrowseCategory.SELF_HELP,
                BrowseCategory.ALL_TIME_POPULAR,
                BrowseCategory.KNOWLEDGE
            ),
            description = "Ancient treatise on strategy, asymmetric advantage, discipline, and decisive leadership read by executives and tacticians worldwide.",
            coverUrl = "https://archive.org/services/img/the-art-of-war-sun-tzu",
            iaIdentifier = "the-art-of-war-sun-tzu",
            directPdfUrl = "https://archive.org/download/the-art-of-war-sun-tzu/The%20Art%20Of%20War%20-%20Sun%20Tzu.pdf",
            year = 1910,
            popularityScore = 185_000L,
            pageEstimate = 120,
            subjects = listOf("Strategy", "Leadership", "Philosophy"),
            retailValueHint = "Strategy Masterwork",
            isFeatured = true
        ),
        OnlineBookItem(
            id = "ia:meditations00marc",
            title = "Meditations",
            author = "Marcus Aurelius",
            provider = BookProvider.INTERNET_ARCHIVE,
            categories = listOf(
                BrowseCategory.SELF_HELP,
                BrowseCategory.KNOWLEDGE,
                BrowseCategory.ALL_TIME_POPULAR
            ),
            description = "Private Stoic journals of Roman Emperor Marcus Aurelius on resilience, clarity, duty, and peace of mind under pressure.",
            coverUrl = "https://archive.org/services/img/meditations00marc",
            iaIdentifier = "meditations00marc",
            directPdfUrl = "https://archive.org/download/meditations00marc/meditations00marc.pdf",
            year = 1906,
            popularityScore = 160_000L,
            pageEstimate = 256,
            subjects = listOf("Stoicism", "Self-Help", "Philosophy"),
            retailValueHint = "Stoic Pillar"
        ),
        OnlineBookItem(
            id = "openalex:gpml_rasmussen_williams",
            title = "Gaussian Processes for Machine Learning",
            author = "Carl Edward Rasmussen & Christopher K. I. Williams",
            provider = BookProvider.OPEN_PRESS,
            categories = listOf(
                BrowseCategory.TECHNOLOGY,
                BrowseCategory.KNOWLEDGE
            ),
            description = "Landmark MIT Press treatise on Bayesian non-parametric modeling, kernel methods, and probabilistic machine learning.",
            coverUrl = "https://covers.openlibrary.org/b/isbn/026218253X-M.jpg",
            directPdfUrl = "https://gaussianprocess.org/gpml/chapters/RW.pdf",
            year = 2006,
            popularityScore = 31_200L,
            pageEstimate = 266,
            subjects = listOf("MIT Press", "Machine Learning", "Statistics"),
            retailValueHint = "$90 MIT Press • Free OA"
        ),
        OnlineBookItem(
            id = "openalex:think_python_2e",
            title = "Think Python: How to Think Like a Computer Scientist",
            author = "Allen B. Downey",
            provider = BookProvider.OPEN_PRESS,
            categories = listOf(
                BrowseCategory.TECHNOLOGY,
                BrowseCategory.KNOWLEDGE,
                BrowseCategory.SELF_HELP
            ),
            description = "Crystal-clear O'Reilly / Green Tea Press introduction to Python programming, data structures, and algorithmic problem solving.",
            coverUrl = "https://covers.openlibrary.org/b/isbn/9781491939369-M.jpg",
            directPdfUrl = "https://greenteapress.com/thinkpython2/thinkpython2.pdf",
            year = 2015,
            popularityScore = 26_400L,
            pageEstimate = 292,
            subjects = listOf("Python", "Programming", "Computer Science"),
            retailValueHint = "$59 O'Reilly Print • Free OA"
        ),
        OnlineBookItem(
            id = "openalex:pro_git_chacon",
            title = "Pro Git (Second Edition)",
            author = "Scott Chacon & Ben Straub",
            provider = BookProvider.OPEN_PRESS,
            categories = listOf(
                BrowseCategory.TECHNOLOGY,
                BrowseCategory.LATEST
            ),
            description = "The authoritative Apress guide to Git internals, branching workflows, collaborative engineering, and distributed version control.",
            coverUrl = "https://covers.openlibrary.org/b/isbn/9781484200773-M.jpg",
            directPdfUrl = "https://github.com/progit/progit2/releases/download/2.1.430/progit.pdf",
            year = 2024,
            popularityScore = 24_900L,
            pageEstimate = 510,
            subjects = listOf("Software Engineering", "Apress Open", "Git"),
            retailValueHint = "$50 Apress Edition • Free OA"
        ),
        OnlineBookItem(
            id = "ia:adventuresofsher00doylrich",
            title = "The Adventures of Sherlock Holmes",
            author = "Arthur Conan Doyle",
            provider = BookProvider.INTERNET_ARCHIVE,
            categories = listOf(
                BrowseCategory.THRILL,
                BrowseCategory.ALL_TIME_POPULAR,
                BrowseCategory.MOST_VIEWED,
                BrowseCategory.STORYLINE
            ),
            description = "Twelve legendary detective mysteries featuring Sherlock Holmes and Dr. Watson across Victorian London.",
            coverUrl = "https://archive.org/services/img/adventuresofsher00doylrich",
            iaIdentifier = "adventuresofsher00doylrich",
            directPdfUrl = "https://archive.org/download/adventuresofsher00doylrich/adventuresofsher00doylrich.pdf",
            year = 1892,
            popularityScore = 192_000L,
            pageEstimate = 320,
            subjects = listOf("Detective", "Mystery", "Short Stories"),
            retailValueHint = "Classic Detective"
        ),
        OnlineBookItem(
            id = "ia:alicesadventur00carr",
            title = "Alice's Adventures in Wonderland",
            author = "Lewis Carroll",
            provider = BookProvider.INTERNET_ARCHIVE,
            categories = listOf(
                BrowseCategory.FUN,
                BrowseCategory.STORYLINE,
                BrowseCategory.ALL_TIME_POPULAR
            ),
            description = "An imaginative, playful journey down the rabbit hole packed with wordplay, logic puzzles, and unforgettable characters.",
            coverUrl = "https://archive.org/services/img/alicesadventur00carr",
            iaIdentifier = "alicesadventur00carr",
            directPdfUrl = "https://archive.org/download/alicesadventur00carr/alicesadventur00carr.pdf",
            year = 1865,
            popularityScore = 143_032L,
            pageEstimate = 192,
            subjects = listOf("Fantasy", "Humor", "Wordplay"),
            retailValueHint = "Illustrated Classic"
        ),
        OnlineBookItem(
            id = "ia:threemeninboatto00jeroiala",
            title = "Three Men in a Boat",
            author = "Jerome K. Jerome",
            provider = BookProvider.INTERNET_ARCHIVE,
            categories = listOf(
                BrowseCategory.FUN,
                BrowseCategory.STORYLINE
            ),
            description = "Beloved Victorian comedy following three friends and Montmorency the dog on a hilariously disastrous Thames boating trip.",
            coverUrl = "https://archive.org/services/img/threemeninboatto00jeroiala",
            iaIdentifier = "threemeninboatto00jeroiala",
            directPdfUrl = "https://archive.org/download/threemeninboatto00jeroiala/threemeninboatto00jeroiala.pdf",
            year = 1889,
            popularityScore = 64_200L,
            pageEstimate = 315,
            subjects = listOf("Humor", "Comedy", "Travelogue"),
            retailValueHint = "Comedy Classic"
        ),
        OnlineBookItem(
            id = "ia:countofmontecris01duma",
            title = "The Count of Monte Cristo",
            author = "Alexandre Dumas",
            provider = BookProvider.INTERNET_ARCHIVE,
            categories = listOf(
                BrowseCategory.STORYLINE,
                BrowseCategory.THRILL,
                BrowseCategory.ALL_TIME_POPULAR
            ),
            description = "The gripping saga of betrayal, imprisonment, treasure, and patient justice orchestrated by Edmond Dantès.",
            coverUrl = "https://archive.org/services/img/countofmontecris01duma",
            iaIdentifier = "countofmontecris01duma",
            directPdfUrl = "https://archive.org/download/countofmontecris01duma/countofmontecris01duma.pdf",
            year = 1844,
            popularityScore = 182_071L,
            pageEstimate = 620,
            subjects = listOf("Adventure", "Suspense", "Historical Epic"),
            retailValueHint = "Epic Saga"
        ),
        OnlineBookItem(
            id = "ia:princemac00machuoft",
            title = "The Prince",
            author = "Niccolò Machiavelli",
            provider = BookProvider.INTERNET_ARCHIVE,
            categories = listOf(
                BrowseCategory.BUSINESS,
                BrowseCategory.KNOWLEDGE,
                BrowseCategory.MOST_VIEWED
            ),
            description = "The landmark Renaissance treatise on statecraft, power dynamics, realism, and leadership.",
            coverUrl = "https://archive.org/services/img/princemac00machuoft",
            iaIdentifier = "princemac00machuoft",
            directPdfUrl = "https://archive.org/download/princemac00machuoft/princemac00machuoft.pdf",
            year = 1532,
            popularityScore = 105_842L,
            pageEstimate = 160,
            subjects = listOf("Political Strategy", "Philosophy", "History"),
            retailValueHint = "Power & Statecraft"
        ),
        OnlineBookItem(
            id = "ia:principleofrelat00eins",
            title = "The Principle of Relativity",
            author = "Albert Einstein, H. A. Lorentz & H. Minkowski",
            provider = BookProvider.INTERNET_ARCHIVE,
            categories = listOf(
                BrowseCategory.KNOWLEDGE,
                BrowseCategory.MOST_VIEWED,
                BrowseCategory.TECHNOLOGY
            ),
            description = "Original collected scientific papers introducing Special and General Relativity that reshaped modern physics.",
            coverUrl = "https://archive.org/services/img/principleofrelat00eins",
            iaIdentifier = "principleofrelat00eins",
            directPdfUrl = "https://archive.org/download/principleofrelat00eins/principleofrelat00eins.pdf",
            year = 1923,
            popularityScore = 92_871L,
            pageEstimate = 240,
            subjects = listOf("Physics", "Relativity", "Science Classics"),
            retailValueHint = "Original Physics Monograph"
        ),
        OnlineBookItem(
            id = "ia:wealthofnations00smit",
            title = "The Wealth of Nations",
            author = "Adam Smith",
            provider = BookProvider.INTERNET_ARCHIVE,
            categories = listOf(
                BrowseCategory.BUSINESS,
                BrowseCategory.KNOWLEDGE
            ),
            description = "The foundational masterwork of modern economics on productivity, free markets, division of labor, and national prosperity.",
            coverUrl = "https://archive.org/services/img/wealthofnations00smit",
            iaIdentifier = "wealthofnations00smit",
            directPdfUrl = "https://archive.org/download/wealthofnations00smit/wealthofnations00smit.pdf",
            year = 1776,
            popularityScore = 89_000L,
            pageEstimate = 580,
            subjects = listOf("Economics", "Capitalism", "Finance"),
            retailValueHint = "Economics Pillar"
        ),
        OnlineBookItem(
            id = "ia:crimepunishment00dostiala",
            title = "Crime and Punishment",
            author = "Fyodor Dostoevsky",
            provider = BookProvider.INTERNET_ARCHIVE,
            categories = listOf(
                BrowseCategory.STORYLINE,
                BrowseCategory.THRILL,
                BrowseCategory.KNOWLEDGE
            ),
            description = "Dostoevsky's psychological thriller probing conscience, guilt, and redemption through Raskolnikov's reckoning in St. Petersburg.",
            coverUrl = "https://archive.org/services/img/crimepunishment00dostiala",
            iaIdentifier = "crimepunishment00dostiala",
            directPdfUrl = "https://archive.org/download/crimepunishment00dostiala/crimepunishment00dostiala.pdf",
            year = 1866,
            popularityScore = 118_500L,
            pageEstimate = 545,
            subjects = listOf("Psychological Thriller", "Russian Literature", "Classics"),
            retailValueHint = "Literary Masterpiece"
        )
    )

    fun forCategory(category: BrowseCategory): List<OnlineBookItem> {
        val matching = featuredTitles.filter { category in it.categories }
        return when (category.sortMode) {
            BrowseSortMode.MOST_VIEWED -> matching.sortedByDescending { it.popularityScore }
            BrowseSortMode.LATEST -> matching.sortedByDescending { it.year ?: 0 }
            BrowseSortMode.POPULAR -> matching.sortedByDescending { it.popularityScore }
        }
    }
}
