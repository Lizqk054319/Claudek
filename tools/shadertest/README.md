# Stanowisko testowe shaderów PostFx

Uruchamia **te same shadery co `PostFx.java`** (czytane prosto z pliku) i ten sam układ przejść
na programowym OpenGL (Mesa llvmpipe, bez okna), na scenie testowej w stylu Minecrafta
(teren z bloków, woda, lawa, pochodnie, chmury, słońce/księżyc, pory dnia, deszcz).

- `python3 shots.py` – renderuje sceny `poludnie, zachod, noc, poranek, deszcz` do `out/*_przed.png` / `*_po.png`.
- `python3 stats.py <sceny>` – nasycenie, jasność i kontrast przed/po.

To NIE jest test w grze: sprawdza kompilację shaderów na prawdziwym sterowniku OpenGL i wygląd efektów
na scenie zastępczej. Ostatecznym testem zawsze jest Minecraft.
