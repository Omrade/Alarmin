"""Rebuild the original Android 8–11 clock hand font (fonttools==4.59.1).
The APK consumes the checked-in font directly. No fonts are downloaded at runtime.
"""
from math import cos, sin, tau
from pathlib import Path
import unicodedata

from fontTools.feaLib.builder import addOpenTypeFeaturesFromString
from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen

DEST = Path(__file__).resolve().parents[1] / "SOURCE/app/src/main/res/font/widget_second_hand.ttf"
DIGITS = [f"d{n}" for n in range(10)]
HANDS = [f"s{n:02}" for n in range(60)]
ORDER = [".notdef", *DIGITS, *HANDS]


def hand(second):
    # Centre of a square em with ascent 800, descent 200. One contour so the hub
    # never cuts a transparent hole in the shaft at small raster sizes.
    angle = tau * second / 60
    points = [(0, 463), (5, 446), (5, 11), (11, 5), (11, -5), (5, -11),
              (5, -62), (15, -78), (0, -101), (-15, -78), (-5, -62),
              (-5, -11), (-11, -5), (-11, 5), (-5, 11), (-5, 446)]
    pen = TTGlyphPen(None)
    for i, (x, y) in enumerate(points):
        px = round(500 + x * cos(angle) + y * sin(angle))
        py = round(300 + y * cos(angle) - x * sin(angle))
        (pen.lineTo if i else pen.moveTo)((px, py))
    pen.closePath()
    return pen.glyph()


def generate():
    builder = FontBuilder(1000, isTTF=True)
    builder.setupGlyphOrder(ORDER)
    # Include non-Latin decimal digits used by Android's locale-aware DateFormat.
    builder.setupCharacterMap({n: DIGITS[unicodedata.decimal(chr(n))]
                               for n in range(0x110000) if chr(n).isdecimal()})
    glyphs = {name: TTGlyphPen(None).glyph() for name in ORDER}
    glyphs.update({name: hand(i) for i, name in enumerate(HANDS)})
    builder.setupGlyf(glyphs)
    builder.setupHorizontalMetrics({name: (500 if name in DIGITS else 1000, glyphs[name].xMin)
                                    for name in ORDER})
    builder.setupHorizontalHeader(ascent=800, descent=-200)
    builder.setupNameTable({"familyName": "Alarmin Second Hand", "styleName": "Regular",
                            "psName": "AlarminSecondHand-Regular",
                            "fullName": "Alarmin Second Hand Regular"})
    builder.setupOS2(sTypoAscender=800, sTypoDescender=-200, sTypoLineGap=0,
                     usWinAscent=800, usWinDescent=200)
    builder.setupPost()
    rules = " ".join(f"sub d{i//10} d{i%10} by {g};" for i, g in enumerate(HANDS))
    addOpenTypeFeaturesFromString(builder.font, "feature rlig { " + rules + " } rlig;")
    builder.font.recalcTimestamp = False
    builder.font["head"].created = builder.font["head"].modified = 3800000000
    DEST.parent.mkdir(parents=True, exist_ok=True)
    builder.save(DEST)


if __name__ == "__main__":
    generate()
