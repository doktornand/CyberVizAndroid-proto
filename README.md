# CyberViz Android

Portage Android de [CyberViz ESP32](https://github.com/KareyPyer/CyberViz) —
aide à la vision par traitement d'image en temps réel, utilisant la caméra et
l'écran du téléphone.

## Architecture

```
CyberVizAndroid/
├── app/src/main/
│   ├── java/com/cyberviz/
│   │   ├── MainActivity.kt          # Cycle de vie, init CameraX
│   │   ├── FrameAnalyzer.kt         # Réception frames RGBA → ImageProcessor
│   │   ├── ImageProcessor.kt        # 26 modes de traitement (Kotlin pur)
│   │   ├── ProcessingMode.kt        # Enum des modes + métadonnées paramètres
│   │   └── CyberVizOverlayView.kt   # Vue custom : rendu bitmap + HUD + gestes
│   ├── res/
│   │   ├── layout/activity_main.xml
│   │   └── values/themes.xml
│   └── AndroidManifest.xml
├── app/build.gradle
├── build.gradle
└── settings.gradle
```

## Correspondance ESP32 → Android

| Composant ESP32          | Équivalent Android              |
|--------------------------|----------------------------------|
| OV2640 (caméra)          | CameraX `ImageAnalysis`          |
| ST7735 TFT 160×128       | `CyberVizOverlayView` plein écran|
| Boutons physiques        | Swipes tactiles + double-tap     |
| Potentiomètre paramètre  | Swipe vertical (mode param)      |
| `esp_camera_fb_get()`    | `ImageProxy` → `IntArray` ARGB   |
| Framebuffer RGB565       | `Bitmap.Config.ARGB_8888`        |

## Les 26 modes

| # | Nom         | Paramètre    | Usage principal                        |
|---|-------------|--------------|----------------------------------------|
| 1 | RAW         | —            | Passthrough                            |
| 2 | LUMINOSITÉ  | exposition   | Compensation lumière faible            |
| 3 | CONTRASTE   | force        | Amélioration lisibilité                |
| 4 | GAMMA       | γ (0.5–5)    | Correction courbe tonale               |
| 5 | HI-CONTRAST | seuil        | Basse vision, forte perte d'acuité     |
| 6 | CONTOURS+   | force        | Renforcement contours (Laplacien)      |
| 7 | CONTOURS    | seuil        | Détection bords seuls (Sobel)          |
| 8 | NÉGATIF     | —            | Photosensibilité inverse               |
| 9 | GRIS        | —            | Réduction charge cognitive             |
|10 | SEUIL       | seuil        | Binarisation haute visibilité          |
|11 | PAL CHAUD   | —            | Compensation deutéranopie (rouge-vert) |
|12 | PAL FROID   | —            | Compensation protanopie                |
|13 | PAL FEU     | —            | Gradient thermique rouge               |
|14 | PAL GLACE   | —            | Gradient bleu-cyan                     |
|15 | PAL NEON    | —            | Amplification lumière verte            |
|16 | DEUTAN      | —            | Simulation/correction deutéranopie     |
|17 | PROTAN      | —            | Simulation/correction protanopie       |
|18 | ZOOM ×2     | —            | Loupe numérique ×2 (centre)            |
|19 | ZOOM ×4     | —            | Loupe numérique ×4                     |
|20 | POSTER      | niveaux 2–8  | Simplification colorimétrique          |
|21 | RELIEF      | —            | Emboss / perception profondeur         |
|22 | FLOU        | —            | Filtre passe-bas (réduction bruit)     |
|23 | NETTETÉ     | force        | Unsharp mask                           |
|24 | NUIT        | gain         | Vision nocturne (amplif. verte)        |
|25 | CROQUIS     | seuil        | Rendu crayon fond blanc                |
|26 | THERMIQUE   | —            | Colormap Jet (style caméra thermique)  |

## Gestes

| Geste                        | Action                              |
|------------------------------|-------------------------------------|
| Swipe gauche                 | Mode suivant                        |
| Swipe droite                 | Mode précédent                      |
| Double-tap                   | Activer / désactiver mode paramètre |
| Swipe haut (mode param)      | Augmenter le paramètre              |
| Swipe bas (mode param)       | Diminuer le paramètre               |
| Long press                   | Aide rapide (Toast)                 |

## HUD

```
┌─────────────────────────────────────────────┐
│                                             │
│        [image traitée plein écran]          │
│                                             │
├─────────────────────────────────────────────┤
│ CONTOURS+          12/26         5 force    │
└─────────────────────────────────────────────┘
  ^cyan                              ^jaune (actif)
```

## Prérequis

- Android Studio Hedgehog (2023.1) ou plus récent
- Android SDK 34
- Téléphone Android 8.0+ (API 26)
- Kotlin 1.9.x

## Compilation

```bash
# Clone
git clone <ce-repo>
cd CyberVizAndroid

# Build debug
./gradlew assembleDebug

# Installer sur device connecté
./gradlew installDebug
```

## Optimisations futures envisageables

- **RenderScript / Vulkan Compute** : traitement GPU pour les modes convolution
  (Contours, Flou, Netteté) — gains 5–10× sur les grandes résolutions
- **Résolution adaptative** : downscale à 320×240 si le CPU < 60 Hz
- **Mode OCR** : intégration ML Kit Text Recognition pour lecture assistée
- **TTS** : synthèse vocale du mode actif (accessibilité motrice)
- **Profils utilisateur** : sauvegarde mode préféré via SharedPreferences
- **Widget flottant** : overlay par-dessus d'autres apps (permission `SYSTEM_ALERT_WINDOW`)

## Notes d'implémentation

### Chaîne de traitement

```
CameraX ImageAnalysis
    ↓ ImageProxy (RGBA_8888)
FrameAnalyzer.analyze()
    ↓ ByteBuffer → IntArray ARGB
ImageProcessor.process()
    ↓ IntArray traité
Bitmap.setPixels()
    ↓ post() UI thread
CyberVizOverlayView.onDraw()
```

### Pourquoi pas PreviewView ?

Le `PreviewView` de CameraX envoie les frames directement au GPU sans passer
par la CPU — idéal pour la performance, mais impossible à intercepter pour
appliquer des filtres. En utilisant `ImageAnalysis` seul avec
`OUTPUT_IMAGE_FORMAT_RGBA_8888`, chaque frame transite par la RAM et peut être
modifiée avant affichage. Contre-partie : latence légèrement supérieure (~30ms),
acceptable pour une aide à la vision.

### Allocation mémoire

`FrameAnalyzer` réutilise les mêmes `IntArray` et `Bitmap` entre les frames
(allocation paresseuse + vérification de taille). Cela évite des passages GC
intempestifs qui causeraient des micro-freezes visibles.
