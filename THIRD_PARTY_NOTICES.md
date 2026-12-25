# Third-party notices for the bundled offline TTS engines

## Tiny-Swara Bengali frontend and model
- Model: Xeven7/tiny-swara, Apache-2.0.
- Frontend algorithm ported from Xeven777/tiny-swara-gh, Apache-2.0.
- Source revision used for the frontend reference: `fa27ce78258a2ed69385cf4d715f0708a3c3fd27`.
- The APK packages the full Apache license at `assets/licenses/TINY-SWARA-APACHE-2.0.txt`.

## Mithi Tiny Android graph runtime
- The Kotlin dynamic ONNX graph pipeline and depth decoder are adapted from NekoSpeak.
- Source revision: `758a327e60f99e5849eeaf5910432c73e964a1fc`.
- License: MIT; full notice is packaged at `app/src/main/assets/licenses/NEKOSPEAK-MIT.txt`.

## eSpeak NG phonemizer
- eSpeak NG 1.52.0, GPL-3.0-or-later.
- Exact corresponding source commit: `4870adfa25b1a32b4361592f1be8a40337c58d6c`.
- Source: https://github.com/espeak-ng/espeak-ng/tree/4870adfa25b1a32b4361592f1be8a40337c58d6c
- The Android build fetches this exact source and builds `libdeadshot_espeak.so`; it does not ship an opaque prebuilt eSpeak binary.
- The APK packages the complete upstream `COPYING` text at `assets/licenses/ESPEAK-NG-GPL-3.0.txt` and a corresponding-source pointer at `assets/licenses/ESPEAK-NG-SOURCE.txt`.
- Voice data is pinned by Git blob SHA-1 and independently recorded with SHA-256 in `tts/asset-manifest.json`.

eSpeak NG is copyleft software. Distributors must preserve the GPL notice and make the exact corresponding source available under GPL-3.0-or-later. The project repository and the pinned upstream source URL are provided for that purpose.


## Misaki English G2P data and number normalization

Mithi Tiny's English and code-mixed Latin runs use the pinned Misaki US gold
and silver pronunciation lexicons, spaCy-style POS tagger weights/metadata,
and number-normalization code from the MIT-licensed NekoSpeak repository
at commit 758a327e60f99e5849eeaf5910432c73e964a1fc. The lexicon JSON assets are
stored gzip-compressed in the APK and SHA-256 verified before installation.
The English number detector and number-to-words implementation are adapted
from the same MIT-licensed NekoSpeak source. Preserve the included
NEKOSPEAK-MIT.txt notice and immutable source revision.
