# TV launcher banner

`tv_banner.xml` is the original app-owned vector source. The runtime banner is an
opaque 640x360 RGB PNG under `app/src/main/res/drawable-nodpi/`, keeping a genuine
16:9 intrinsic ratio without density scaling or transparent margins. Legacy
launchers can load it as a regular BitmapDrawable without vector inflation.
The normal square launcher icon is intentionally unchanged. Since 0.1.16 the
whole card is red, rather than a red left strip next to a near-black text area:
the latter visually merged into CleanYourTV's dark dock in the user's photo.

To regenerate in a local virtual environment (Cairo must be installed):

```sh
python3 -m pip install CairoSVG==2.9.1 Pillow==13.0.0
DYLD_FALLBACK_LIBRARY_PATH=/opt/homebrew/lib python3 scripts/render-tv-banner.py
```

Application and Leanback activity both declare `@drawable/tv_banner`. Do not keep
a same-named vector in `drawable/`: selection between resource configurations
would make legacy-launcher behavior ambiguous. Device display still needs
verification; source inspection alone does not prove which fallback was taken.
