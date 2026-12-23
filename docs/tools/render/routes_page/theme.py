"""theme.css: StarView's colours over Galaxy (GalaxyWebPool.getCSS with CarUi's colours), as RoutesPage puts them on the page.
python3 theme.py <app>/app/src/main/java/com/starpilot/starview > theme.css"""
import re, sys, textwrap
src = open(sys.argv[1] + "/GalaxyWebPool.java").read()
ui = open(sys.argv[1] + "/CarUi.java").read()
cols = {m.group(1): "#%02X%02X%02X" % tuple(int(x) for x in m.group(2, 3, 4))
        for m in re.finditer(r"private static final int (\w+) = Color\.rgb\((\d+), (\d+), (\d+)\);", ui)}
i = src.index('return StringsKt.trimIndent("'); j = src.index('");\n', i)
expr = src[i + len('return StringsKt.trimIndent('):j + 1]
expr = re.sub(r'" \+ hex\(CarUi\.Companion\.get([A-Z_]+)\(\)\) \+ "', lambda m: cols[m.group(1)], expr)
print(textwrap.dedent(expr.strip()[1:-1].encode().decode("unicode_escape")))
