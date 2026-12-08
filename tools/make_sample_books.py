import io, os, sys, zipfile
import pymupdf, py7zr
out = sys.argv[1]
os.makedirs(out, exist_ok=True)
P = lambda n: os.path.join(out, n)
para = "Он шёл по улице, и снег скрипел под ногами. " * 12
chapters = [(f"Глава {i}", "\n".join(f"<p>{para}</p>" for _ in range(6))) for i in range(1, 6)]

# EPUB 2
def epub(path):
    z = zipfile.ZipFile(path, "w")
    z.writestr("mimetype", "application/epub+zip", compress_type=zipfile.ZIP_STORED)
    z.writestr("META-INF/container.xml", '<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>')
    items = "".join(f'<item id="c{i}" href="c{i}.xhtml" media-type="application/xhtml+xml"/>' for i in range(len(chapters))) + '<item id="notes" href="notes.xhtml" media-type="application/xhtml+xml"/>'
    spine = "".join(f'<itemref idref="c{i}"/>' for i in range(len(chapters))) + '<itemref idref="notes"/>'

    z.writestr("OEBPS/content.opf", f'<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="2.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Тестовая EPUB</dc:title><dc:identifier id="id">x</dc:identifier><dc:language>ru</dc:language></metadata><manifest>{items}<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/></manifest><spine toc="ncx">{spine}</spine></package>')
    nav = "".join(f'<navPoint id="n{i}" playOrder="{i+1}"><navLabel><text>{t}</text></navLabel><content src="c{i}.xhtml"/></navPoint>' for i, (t, _) in enumerate(chapters))
    z.writestr("OEBPS/toc.ncx", f'<?xml version="1.0"?><ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1"><head/><docTitle><text>Тестовая EPUB</text></docTitle><navMap>{nav}</navMap></ncx>')
    for i, (t, body) in enumerate(chapters):
        if i == 0: body = '<p>Сноска здесь<a href="notes.xhtml#n1">[1]</a> и тут<a href="notes.xhtml#n2">[2]</a>.</p>' + body
        z.writestr(f"OEBPS/c{i}.xhtml", f'<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>{t}</title></head><body><h1>{t}</h1>{body}</body></html>')
    z.writestr("OEBPS/notes.xhtml", '<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>Примечания</title></head><body><h1>Примечания</h1><p id="n1">1. Первая сноска EPUB.</p><p id="n2">2. Вторая сноска EPUB, подлиннее.</p></body></html>')
    z.close()
epub(P("01-epub.epub"))

fb2 = ('<?xml version="1.0" encoding="utf-8"?><FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" xmlns:l="http://www.w3.org/1999/xlink"><description><title-info><book-title>Тестовая FB2</book-title><lang>ru</lang></title-info></description><body>'
       + '<section><p>Сноска здесь<a l:href="#n1" type="note">[1]</a> и тут<a l:href="#n2" type="note">[2]</a>.</p></section>'
       + "".join(f"<section><title><p>{t}</p></title>" + "".join(f"<p>{para}</p>" for _ in range(6)) + "</section>" for t, _ in chapters)
       + '</body><body name="notes"><title><p>Примечания</p></title>'
       + '<section id="n1"><title><p>1</p></title><p>Первая сноска FB2.</p><p>Её второй абзац.</p></section>'
       + '<section id="n2"><title><p>2</p></title><p>Вторая сноска FB2.</p></section>'
       + "</body></FictionBook>")
open(P("02-fb2.fb2"), "w", encoding="utf-8").write(fb2)
with zipfile.ZipFile(P("03-fb2zip.fb2.zip"), "w", zipfile.ZIP_DEFLATED) as z: z.writestr("book.fb2", fb2)
open(P("04-txt.txt"), "w", encoding="utf-8").write("Простой текст\n\n" + "\n\n".join(para for _ in range(20)))
open(P("05-md.md"), "w", encoding="utf-8").write("# Заголовок Markdown\n\n**Жирный** и *курсив*.\n\n- пункт 1\n- пункт 2\n\n" + para)
open(P("06-html.html"), "w", encoding="utf-8").write("<html><head><meta charset='utf-8'><title>HTML</title></head><body><h1>HTML книга</h1>" + chapters[0][1] + "</body></html>")
rtf = "{\\rtf1\\ansi\\ansicpg1251{\\fonttbl{\\f0 Times New Roman;}}\\f0\\fs28 " + "".join("\\'%02x" % b for b in "Тест RTF: ".encode("cp1251")) + "{\\b " + "".join("\\'%02x" % b for b in "жирный".encode("cp1251")) + "}\\par " + ("".join("\\'%02x" % b if b > 127 else chr(b) for b in para.encode("cp1251")) + "\\par ") * 10 + "}"
open(P("07-rtf.rtf"), "w", encoding="latin-1").write(rtf)
with zipfile.ZipFile(P("08-odt.odt"), "w") as z:
    z.writestr("mimetype", "application/vnd.oasis.opendocument.text", compress_type=zipfile.ZIP_STORED)
    z.writestr("content.xml", '<?xml version="1.0" encoding="UTF-8"?><office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:style="urn:oasis:names:tc:opendocument:xmlns:style:1.0" xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0" xmlns:fo="urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0"><office:automatic-styles><style:style style:name="T1" style:family="text"><style:text-properties fo:font-weight="bold"/></style:style></office:automatic-styles><office:body><office:text><text:h text:outline-level="1">ODT документ</text:h><text:p>Это <text:span text:style-name="T1">жирный</text:span> текст.</text:p>' + f"<text:p>{para}</text:p>" * 10 + '</office:text></office:body></office:document-content>')
CT = '<?xml version="1.0"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>'
with zipfile.ZipFile(P("09-docx.docx"), "w") as z:
    z.writestr("[Content_Types].xml", CT)
    z.writestr("_rels/.rels", '<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>')
    z.writestr("word/document.xml", '<?xml version="1.0"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:rPr><w:b/></w:rPr><w:t>DOCX документ</w:t></w:r></w:p>' + f'<w:p><w:r><w:t>{para}</w:t></w:r></w:p>' * 10 + '</w:body></w:document>')
# PDF with outline
d = pymupdf.open()
for i in range(5):
    pg = d.new_page(); pg.insert_text((72, 72), f"PDF page {i+1}", fontsize=24)
d.set_toc([[1, f"Chapter {i+1}", i + 1] for i in range(5)]); d.save(P("10-pdf.pdf"))
# Comic images
imgs = []
for i in range(1, 4):
    pix = pymupdf.Pixmap(pymupdf.csRGB, pymupdf.IRect(0, 0, 600, 900), 0); pix.clear_with(200 - i * 40)
    imgs.append((f"page{i}.png", pix.tobytes("png")))
with zipfile.ZipFile(P("11-cbz.cbz"), "w") as z:
    for n, b in reversed(imgs): z.writestr(n, b)
with py7zr.SevenZipFile(P("12-cb7.cb7"), "w") as z:
    for n, b in imgs: z.writestr(b, n)
open(P("13-image.png"), "wb").write(imgs[0][1])
print(sorted(os.listdir(out)))
