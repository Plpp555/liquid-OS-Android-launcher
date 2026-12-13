# Third-party notices / 第三者のソフトウェアについて

Liquid Launcher の一部は、次の公開プロジェクトの考え方とコードに基づいています。
Parts of Liquid Launcher are based on the ideas and code of the following open-source projects.

## AndroidLiquidGlass (Backdrop)

- https://github.com/Kyant0/AndroidLiquidGlass
- Copyright 2025 Kyant
- Licensed under the Apache License, Version 2.0 — http://www.apache.org/licenses/LICENSE-2.0
- 使用箇所 / Used in: `app/src/main/java/com/aa/launcher/ui/glass/GlassRefraction.kt`
  (rounded-rectangle SDF and its gradient, circular refraction profile of the lens shader; modified)

## Liquid Glass UI

- https://github.com/bilalgursen/liquid-glass
- Copyright (c) 2026 Bilal Abdullah Gürşen
- 使用箇所 / Used in: `app/src/main/java/com/aa/launcher/ui/glass/GlassRefraction.kt`
  (three-tap R/G/B dispersion of the bend; modified)
- 使用箇所 / Used in: `app/src/main/java/com/aa/launcher/ui/glass/GlassControls.kt`
  (the Switch and RangeSlider controls: sizes, spring physics, pressed-lens interpolation and the lens
  shader, ported from TypeScript/GLSL to Kotlin/AGSL; modified)

```
MIT License

Copyright (c) 2026 Bilal Abdullah Gürşen

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
