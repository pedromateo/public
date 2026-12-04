"""Pruebas de la web en navegador real (Playwright). Datos deterministas desde conftest.py."""
import json

from playwright.sync_api import expect

MOVIL = {"width": 390, "height": 844}
ESCRITORIO = {"width": 1280, "height": 800}


def cards(page):
    return page.locator(".card")


def abrir_filtros(page):
    if page.locator("#panel").is_hidden():
        page.click("#toggle")
    expect(page.locator("#panel")).to_be_visible()


def chip(page, nombre):
    return page.locator(f'#cat .chip[data-v="{nombre}"]')


def when_chip(page, valor):
    return page.locator(f'#when .chip[data-v="{valor}"]')


def abrir_modal(page, i=0):
    cards(page).nth(i).get_by_role("button", name="Más info").click()
    expect(page.locator("#modal")).to_be_visible()


# ---------------------------------------------------------------- carga, cabecera y tarjetas
def test_carga_cabecera_y_tarjetas(app):
    expect(cards(app)).to_have_count(5)
    expect(app.locator("#count")).to_have_text("5 eventos")
    assert app.errors == []

    expect(app.locator("#title")).to_have_text("agenda.murcia")
    expect(app.locator("#title b")).to_have_text("agenda")
    assert app.title() == "agenda.murcia"
    expect(app.locator("h1 img")).to_have_attribute("src", "favicon.svg")
    img, title = app.locator("h1 img").bounding_box(), app.locator("#title").bounding_box()
    assert img["x"] + img["width"] <= title["x"] + 1

    assert cards(app).locator("h2").all_inner_texts() == [
        "Musical Romea", "Expo Fuensanta", "Concierto Rock", "Cuentos de Navidad", "Hamlet <b>"
    ]
    assert app.locator(".card h2", has_text="Hamlet").inner_html() == "Hamlet &lt;b&gt;"

    c0 = cards(app).first
    expect(c0).to_contain_text("Cuándo:")
    expect(c0).to_contain_text("20:00")
    expect(c0).to_contain_text("Teatro Romea, Murcia")
    expect(c0).to_contain_text("10 €")
    expect(cards(app).nth(3)).not_to_contain_text("Precio:")
    expect(cards(app).nth(4)).to_contain_text("–")
    expect(cards(app).nth(4)).to_contain_text("20:00; 21:00")

    app.set_viewport_size(ESCRITORIO)
    assert app.evaluate("document.documentElement.scrollWidth <= window.innerWidth")
    assert len({round(c.bounding_box()["x"]) for c in cards(app).all()}) > 1

    app.set_viewport_size(MOVIL)
    assert app.evaluate("document.documentElement.scrollWidth <= window.innerWidth")
    assert len({round(c.bounding_box()["x"]) for c in cards(app).all()}) == 1
    h = app.locator("header")
    assert h.evaluate("e => getComputedStyle(e).position") == "sticky"
    assert float(h.evaluate("e => getComputedStyle(e).paddingTop").removesuffix("px")) >= 12
    app.evaluate("document.body.style.minHeight='4000px'; document.body.offsetHeight; window.scrollTo(0, 100)")
    expect(app.locator("#panel")).to_be_hidden()
    app.evaluate("window.scrollTo(0, 800)")
    expect(h).to_have_class("hide")
    app.evaluate("window.scrollTo(0, 700)")
    expect(h).not_to_have_class("hide")


# ---------------------------------------------------------------- buscador
def test_buscador(app):
    expect(app.locator("#q")).to_have_attribute("placeholder", 'Escribe "Sala REM"...')
    app.fill("#q", "descripcion de concierto")
    expect(app.locator("#q")).to_have_attribute("placeholder", "")
    expect(cards(app)).to_have_count(1)
    expect(app.locator("#count")).to_have_text("1 evento")
    app.fill("#q", "sala rem")
    expect(cards(app).first).to_contain_text("Concierto Rock")

    app.fill("#q", "zzzzzz")
    expect(app.locator(".empty")).to_have_text("No hay eventos que coincidan con la búsqueda.")
    expect(app.locator("#count")).to_have_text("0 eventos")

    app.fill("#q", "")
    expect(app.locator("#q")).to_have_attribute("placeholder", 'Escribe "Sala REM"...')
    expect(cards(app)).to_have_count(5)


# ---------------------------------------------------------------- filtros y panel
def test_panel_escritorio_y_movil(app, page, site):
    # En escritorio arranca desplegado y se puede colapsar
    expect(app.locator("#panel")).to_be_visible()
    expect(app.locator("#toggle")).to_have_attribute("aria-expanded", "true")
    app.click("#q")
    expect(app.locator("#panel")).to_be_visible()
    app.click("#toggle")
    expect(app.locator("#panel")).to_be_hidden()
    expect(app.locator("#toggle")).to_have_attribute("aria-expanded", "false")
    abrir_filtros(app)
    app.evaluate("document.body.style.minHeight='4000px'; window.scrollTo(0, 60)")
    expect(app.locator("#panel")).to_be_hidden()
    expect(app.locator("#toggle")).to_have_attribute("aria-expanded", "false")

    # En móvil arranca colapsado y se cierra al pulsar fuera, en una tarjeta o en toggle
    page.set_viewport_size(MOVIL)
    page.goto(site["url"] + "/index.html")
    page.wait_for_selector(".card")
    expect(page.locator("#panel")).to_be_hidden()
    expect(page.locator("#toggle")).to_have_attribute("aria-expanded", "false")

    abrir_filtros(page)
    page.click("#count")
    expect(page.locator("#panel")).to_be_hidden()

    abrir_filtros(page)
    cards(page).first.locator("h2").click()
    expect(page.locator("#panel")).to_be_hidden()

    abrir_filtros(page)
    page.click("#toggle")
    expect(page.locator("#panel")).to_be_hidden()

    abrir_filtros(page)
    page.evaluate("document.body.style.minHeight='4000px'; window.scrollTo(0, 60)")
    expect(page.locator("#panel")).to_be_hidden()


def test_chips_orden_multiseleccion_y_etiquetas(app):
    abrir_filtros(app)
    assert app.locator("#panel .group h3").all_text_contents() == ["Cuándo", "Categoría"]
    assert app.locator("#when .chip").all_inner_texts() == ["Hoy", "Esta semana", "Este mes", "Elegir fechas"]
    assert app.locator("#cat .chip").all_inner_texts() == ["Música", "Teatro", "Infantil", "Exposiciones"]

    chip(app, "Música").click()
    expect(cards(app)).to_have_count(2)
    expect(app.locator("#toggle")).to_have_text("Filtros · 2")
    expect(app.locator("#active .sel")).to_have_text(["Esta semana ×", "Música ×"])
    expect(app.locator("#panel")).to_be_visible()

    chip(app, "Infantil").click()
    expect(cards(app)).to_have_count(3)
    expect(app.locator("#toggle")).to_have_text("Filtros · 3")

    app.click('#active .sel[data-v="Música"]')
    expect(app.locator("#panel")).to_be_visible()
    expect(chip(app, "Música")).to_have_attribute("aria-pressed", "false")
    expect(app.locator("#toggle")).to_have_text("Filtros · 2")

    app.click('#active .sel[data-v="Infantil"]')
    expect(cards(app)).to_have_count(5)
    expect(app.locator("#toggle")).to_have_text("Filtros · 1")

    chip(app, "Música").click()
    chip(app, "Teatro").click()
    app.click("#clear")
    expect(cards(app)).to_have_count(5)
    expect(app.locator("#active .sel")).to_have_count(0)
    expect(app.locator("#toggle")).to_have_text("Filtros")
    # Al recargar tras quitar todos, no vuelve a activar "Esta semana"
    app.reload()
    app.wait_for_selector(".card")
    expect(app.locator("#active .sel")).to_have_count(0)
    expect(app.locator("#toggle")).to_have_text("Filtros")


def test_filtros_localstorage_persistencia_y_errores(app):
    abrir_filtros(app)
    chip(app, "Música").click()
    app.fill("#q", "rock")
    saved = json.loads(app.evaluate("localStorage.getItem('test.filtros')"))
    assert saved == {"q": "rock", "when": ["week"], "cat": ["Música"]}
    app.reload()
    app.wait_for_selector(".card")
    expect(app.locator("#q")).to_have_value("rock")
    expect(cards(app)).to_have_count(1)
    expect(app.locator("#active .sel")).to_have_text(["Esta semana ×", "Música ×"])

    app.evaluate("localStorage.setItem('test.filtros', JSON.stringify({q:'', when:[], cat:['Fantasma']}))")
    app.reload()
    app.wait_for_selector(".card")
    expect(cards(app)).to_have_count(5)

    app.evaluate("localStorage.setItem('test.filtros', '{no es json')")
    app.reload()
    expect(cards(app)).to_have_count(5)


# ---------------------------------------------------------------- filtros de tiempo (Cuándo)
def test_cuando_hoy_semana_mes_y_fechas_personalizadas(page, site):
    from datetime import date, timedelta
    today = date.today()
    d = lambda n: (today + timedelta(days=n)).isoformat()
    custom_data = {
        "generado": d(0),
        "total": 4,
        "web": site["data"]["web"],
        "eventos": [
            {**site["data"]["eventos"][0], "titulo": "Evento Pasado", "fecha_inicio": d(-1), "fecha_fin": d(-1), "fecha_orden": d(-1)},
            {**site["data"]["eventos"][0], "titulo": "Evento Hoy", "fecha_inicio": d(0), "fecha_fin": d(0), "fecha_orden": d(0)},
            {**site["data"]["eventos"][1], "titulo": "Evento Semana", "fecha_inicio": d(3), "fecha_fin": d(3), "fecha_orden": d(3)},
            {**site["data"]["eventos"][2], "titulo": "Evento Mes", "fecha_inicio": d(15), "fecha_fin": d(15), "fecha_orden": d(15)},
            {**site["data"]["eventos"][3], "titulo": "Evento Lejano", "fecha_inicio": d(45), "fecha_fin": d(45), "fecha_orden": d(45)},
        ],
    }
    page.route("**/events.json", lambda r: r.fulfill(status=200, content_type="application/json", body=json.dumps(custom_data)))
    page.goto(site["url"] + "/index.html")
    page.wait_for_selector(".card")

    # Por defecto: "Esta semana" (d(0) y d(3))
    expect(cards(page)).to_have_count(2)
    assert cards(page).locator("h2").all_inner_texts() == ["Evento Hoy", "Evento Semana"]
    expect(page.locator("#active .sel")).to_have_text(["Esta semana ×"])

    # Cambiar a "Hoy"
    page.click("#clear")
    expect(cards(page)).to_have_count(4)
    when_chip(page, "today").click()
    expect(cards(page)).to_have_count(1)
    assert cards(page).locator("h2").all_inner_texts() == ["Evento Hoy"]
    expect(page.locator("#active .sel")).to_have_text(["Hoy ×"])

    # Cambiar a "Este mes" (d(0), d(3), d(15))
    page.click("#clear")
    when_chip(page, "month").click()
    expect(cards(page)).to_have_count(3)
    assert cards(page).locator("h2").all_inner_texts() == ["Evento Hoy", "Evento Semana", "Evento Mes"]

    # Elegir fechas personalizadas (d(14)..d(16) -> solo Evento Mes)
    page.click("#clear")
    page.click("#when-pick")
    expect(page.locator("#when-custom")).to_be_visible()
    page.evaluate("() => { window.__picker = false; document.getElementById('when-to').showPicker = () => { window.__picker = true; }; }")
    page.fill("#when-from", d(14))
    page.wait_for_function("() => window.__picker")
    assert page.evaluate("document.activeElement.id") == "when-to"
    page.fill("#when-to", d(16))
    page.click("#when-apply")
    expect(page.locator("#when-custom")).to_be_hidden()
    expect(cards(page)).to_have_count(1)
    assert cards(page).locator("h2").all_inner_texts() == ["Evento Mes"]
    expect(page.locator("#active .sel")).to_have_count(1)

    # Añadir otra fecha personalizada reemplaza la anterior (no duplica)
    page.click("#when-pick")
    page.fill("#when-from", d(0))
    page.fill("#when-to", d(0))
    page.click("#when-apply")
    expect(page.locator("#active .sel")).to_have_count(1)
    expect(cards(page)).to_have_count(1)
    assert cards(page).locator("h2").all_inner_texts() == ["Evento Hoy"]

    # Restaurar rango d(14)..d(16) para comprobar persistencia y ×
    page.click("#when-pick")
    page.fill("#when-from", d(14))
    page.fill("#when-to", d(16))
    page.click("#when-apply")

    # Persiste en localStorage y se quita con ×
    page.reload()
    page.wait_for_selector(".card")
    expect(cards(page)).to_have_count(1)
    page.locator("#active .sel").click()
    expect(cards(page)).to_have_count(4)


def test_categoria_especial_navidad_con_fondo_rojo(page, site):
    from datetime import date
    d0 = date.today().isoformat()
    navidad_data = {
        "generado": d0,
        "total": 2,
        "web": {**site["data"]["web"], "orden_categorias": ["Navidad", "Música"]},
        "eventos": [
            {**site["data"]["eventos"][0], "titulo": "Concierto de Navidad", "categorias": ["Música", "Navidad"], "fecha_inicio": d0, "fecha_fin": d0, "fecha_orden": d0},
            {**site["data"]["eventos"][1], "titulo": "Concierto Normal", "categorias": ["Música"], "fecha_inicio": d0, "fecha_fin": d0, "fecha_orden": d0},
        ],
    }
    page.route("**/events.json", lambda r: r.fulfill(status=200, content_type="application/json", body=json.dumps(navidad_data)))
    page.goto(site["url"] + "/index.html")
    page.wait_for_selector(".card")

    nav_chip = chip(page, "Navidad")
    mus_chip = chip(page, "Música")
    assert nav_chip.evaluate("e => getComputedStyle(e).backgroundColor") == "rgb(196, 30, 58)"
    assert mus_chip.evaluate("e => getComputedStyle(e).backgroundColor") == "rgb(255, 255, 255)"

    nav_chip.click()
    expect(cards(page)).to_have_count(1)
    assert cards(page).locator("h2").all_inner_texts() == ["Concierto de Navidad"]


# ---------------------------------------------------------------- modal y compartir
def test_modal_contenido_y_enlaces(app):
    abrir_modal(app, 0)
    m = app.locator("#modal")
    expect(m.locator(".tag")).to_have_text(["Teatro", "Música"])
    expect(m.locator("h2")).to_have_text("Musical Romea")
    expect(m.locator(".sub2")).to_have_text("Con orquesta")
    expect(m).to_contain_text("Teatro Romea, Murcia")
    expect(m).to_contain_text("10 €")
    expect(m.locator(".full")).to_have_text("Descripción de Musical Romea.")

    links = m.locator(".url a")
    expect(links).to_have_count(2)
    for i in range(2):
        expect(links.nth(i)).to_have_attribute("target", "_blank")
        expect(links.nth(i)).to_have_attribute("rel", "noopener")
    expect(links.first).to_have_attribute("href", "https://example.com/Musical-Romea")
    expect(links.nth(1)).to_have_attribute("href", "https://tickets.example.com/romea")
    app.get_by_role("button", name="Volver").click()
    expect(m).to_be_hidden()

    abrir_modal(app, 1)
    expect(m.locator(".url a")).to_have_count(1)
    app.get_by_role("button", name="Volver").click()
    expect(m).to_be_hidden()

    abrir_modal(app, 4)
    assert app.locator("#m-title").inner_html() == "Hamlet &lt;b&gt;"
    app.get_by_role("button", name="Volver").click()
    expect(m).to_be_hidden()

    abrir_filtros(app)
    chip(app, "Infantil").click()
    abrir_modal(app, 0)
    expect(m.locator("h2")).to_have_text("Cuentos de Navidad")


def test_modal_cierre_y_navegacion(app):
    abrir_modal(app)
    app.keyboard.press("Escape")
    expect(app.locator("#modal")).to_be_hidden()
    assert app.url.endswith("index.html")

    abrir_modal(app)
    app.go_back()
    expect(app.locator("#modal")).to_be_hidden()
    expect(cards(app)).to_have_count(5)

    for _ in range(3):
        abrir_modal(app, 1)
        app.get_by_role("button", name="Volver").click()
        expect(app.locator("#modal")).to_be_hidden()
    assert app.evaluate("history.length") <= 5

    abrir_filtros(app)
    chip(app, "Música").click()
    app.fill("#q", "rock")
    abrir_modal(app, 0)
    app.get_by_role("button", name="Volver").click()
    expect(app.locator("#modal")).to_be_hidden()
    expect(app.locator("#q")).to_have_value("rock")
    expect(cards(app)).to_have_count(1)
    expect(app.locator("#active .sel")).to_have_text(["Esta semana ×", "Música ×"])


def test_modal_responsive_y_compartir(app):
    app.set_viewport_size(MOVIL)
    abrir_modal(app, 0)
    box = app.locator("#modal").bounding_box()
    assert box["width"] >= MOVIL["width"] - 1 and box["height"] >= MOVIL["height"] - 1
    expect(app.get_by_role("button", name="Volver")).to_be_in_viewport()
    app.get_by_role("button", name="Volver").click()

    app.set_viewport_size(ESCRITORIO)
    abrir_modal(app, 0)
    m = app.locator("#modal").bounding_box()
    assert m["width"] <= 641 and m["width"] < ESCRITORIO["width"] - 100
    b = app.locator("#m-share").bounding_box()
    assert b["x"] > m["x"] + m["width"] / 2 and b["y"] < m["y"] + 80
    assert b["width"] <= 40 and app.locator("#m-share svg").count() == 1

    # Fallo de portapapeles
    app.evaluate("""() => {
        Object.defineProperty(navigator, 'share', { value: undefined, configurable: true });
        Object.defineProperty(navigator, 'clipboard', { value: { writeText: async () => { throw new Error('no'); } }, configurable: true });
    }""")
    app.click("#m-share")
    expect(app.locator("#m-toast")).to_have_text("No se pudo copiar")

    # Copia al portapapeles sin Web Share y el toast desaparece
    app.evaluate("""() => {
        window.__copied = null;
        Object.defineProperty(navigator, 'clipboard', { value: { writeText: async t => { window.__copied = t; } }, configurable: true });
    }""")
    app.click("#m-share")
    expect(app.locator("#m-toast")).to_have_text("Copiado al portapapeles")
    copied = app.evaluate("window.__copied")
    assert "Musical Romea" in copied and copied.endswith("https://example.com/Musical-Romea")
    expect(app.locator("#m-toast")).to_be_hidden(timeout=4000)

    # Usa navigator.share si existe
    app.evaluate("""() => {
        window.__shared = null;
        Object.defineProperty(navigator, 'share', { value: async d => { window.__shared = d; }, configurable: true });
    }""")
    app.click("#m-share")
    data = app.evaluate("window.__shared")
    assert data["title"] == "Musical Romea"
    assert data["url"] == "https://example.com/Musical-Romea"


# ---------------------------------------------------------------- robustez
def test_carga_de_datos_y_fallbacks(page, site):
    # Fallback a events.json si falta events.js, y refresco sin caché
    data2 = json.loads(json.dumps(site["data"]))
    data2["eventos"] = data2["eventos"][:2]
    calls = []

    def handler(route):
        calls.append(route.request.url)
        payload = site["data"] if len(calls) == 1 else data2
        route.fulfill(status=200, content_type="application/json",
                      headers={"Cache-Control": "public, max-age=3600"},
                      body=json.dumps(payload))

    page.route("**/events.js", lambda r: r.fulfill(status=404, body=""))
    page.route("**/events.json", handler)
    page.goto(site["url"] + "/index.html")
    expect(cards(page)).to_have_count(5)
    page.reload()
    expect(cards(page)).to_have_count(2)
    assert len(calls) == 2

    # Mensaje de error si fallan ambos
    page.unroute("**/events.json")
    page.route("**/events.json", lambda r: r.fulfill(status=500, body="x"))
    page.goto(site["url"] + "/index.html")
    expect(page.locator(".empty")).to_have_text("No se pudieron cargar los eventos.")


def test_orden_por_duracion_y_hora_con_json_desfasado(page, site):
    """Con un JSON generado en un día previo, los eventos en curso no deben adelantar a los de hoy."""
    from datetime import date, timedelta
    hoy = date.today()
    d = lambda n: (hoy + timedelta(days=n)).isoformat()
    base = {k: v for k, v in site["data"]["eventos"][0].items()}

    def ev(titulo, ini, fin=None, horario="20:00", fecha_orden=None):
        return {**base, "titulo": titulo, "fecha_inicio": ini, "fecha_fin": fin or ini,
                "fecha_texto": ini, "horario": horario, "fecha_orden": fecha_orden or ini}

    payload = {
        **site["data"],
        "generado": d(-1),
        "eventos": [
            ev("Expo en curso", d(-5), d(30), horario="10:00", fecha_orden=d(-1)),
            ev("Festival 3 días", d(-1), d(2), horario="18:00", fecha_orden=d(-1)),
            ev("Evento sin hora", d(0), horario=None),
            ev("Concierto tarde", d(0), horario="22:00"),
            ev("Concierto temprano", d(0), horario="19:00"),
            ev("Concierto mañana", d(1), horario="18:00"),
        ],
    }
    page.route("**/events.json", lambda r: r.fulfill(
        status=200, content_type="application/json", body=json.dumps(payload)))
    page.goto(site["url"] + "/index.html")
    assert cards(page).locator("h2").all_inner_texts() == [
        "Concierto temprano",
        "Concierto tarde",
        "Evento sin hora",
        "Festival 3 días",
        "Expo en curso",
        "Concierto mañana",
    ]


def test_web_real_con_events_json_del_proyecto():
    """El index.html real debe poder consumir el events.json real (esquema compatible)."""
    from pathlib import Path
    d = json.loads((Path(__file__).resolve().parent.parent / "events.json").read_text(encoding="utf-8"))
    claves = {"titulo", "fecha_inicio", "fecha_fin", "lugar", "enlace", "categorias"}
    assert all(claves <= set(e) for e in d["eventos"])
