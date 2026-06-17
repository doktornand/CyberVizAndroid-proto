package com.cyberviz

enum class ProcessingMode(
    val displayName: String,
    val paramLabel: String,
    val paramMin: Float,
    val paramMax: Float,
    val paramDefault: Float,
    val paramStep: Float
) {
    // ── Modes de base ──────────────────────────────────────────────────────────
    RAW       ("RAW",        "—",        0f,   0f,   0f,    0f),
    LUMINOSITE("LUMINOSITÉ", "expo",     0f, 100f,  50f,    5f),
    CONTRASTE ("CONTRASTE",  "force",    0f, 100f,  50f,    5f),
    GAMMA     ("GAMMA",      "γ",        0.5f, 5f,  1f,   0.2f),

    // ── Accessibilité visuelle ─────────────────────────────────────────────────
    HI_CONTRAST("HI-CONTRAST","seuil",  50f, 100f,  70f,   5f),
    CONTOURS_P ("CONTOURS+",  "force",   1f,  20f,   5f,   1f),
    CONTOURS   ("CONTOURS",   "seuil",   5f,  60f,  20f,   5f),
    NEGATIF    ("NÉGATIF",    "—",       0f,   0f,   0f,   0f),
    GRIS       ("GRIS",       "—",       0f,   0f,   0f,   0f),
    SEUIL      ("SEUIL",      "seuil",  10f, 245f, 128f,  10f),

    // ── Palettes (daltonisme / amblyopie) ─────────────────────────────────────
    PAL_CHAUD  ("PAL CHAUD",  "—",       0f,   0f,   0f,   0f),
    PAL_FROID  ("PAL FROID",  "—",       0f,   0f,   0f,   0f),
    PAL_FEU    ("PAL FEU",    "—",       0f,   0f,   0f,   0f),
    PAL_GLACE  ("PAL GLACE",  "—",       0f,   0f,   0f,   0f),
    PAL_NEON   ("PAL NEON",   "—",       0f,   0f,   0f,   0f),
    DEUTAN     ("DEUTAN",     "—",       0f,   0f,   0f,   0f),
    PROTAN     ("PROTAN",     "—",       0f,   0f,   0f,   0f),

    // ── Zoom numérique ────────────────────────────────────────────────────────
    ZOOM_2X    ("ZOOM ×2",    "—",       0f,   0f,   0f,   0f),
    ZOOM_4X    ("ZOOM ×4",    "—",       0f,   0f,   0f,   0f),

    // ── Traitements créatifs ──────────────────────────────────────────────────
    POSTER     ("POSTER",     "niveaux", 2f,   8f,   4f,   1f),
    RELIEF     ("RELIEF",     "—",       0f,   0f,   0f,   0f),
    FLOU       ("FLOU",       "—",       0f,   0f,   0f,   0f),
    NETTETE    ("NETTETÉ",    "force",   5f,  20f,  10f,   1f),
    NUIT       ("NUIT",       "gain",   20f, 100f,  50f,   5f),
    CROQUIS    ("CROQUIS",    "seuil",  10f,  80f,  30f,   5f),
    THERMIQUE  ("THERMIQUE",  "—",       0f,   0f,   0f,   0f);

    fun hasParam() = paramMin < paramMax
}
