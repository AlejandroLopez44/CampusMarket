package control;

import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import control.CampusMarketApplication.RespuestaApi;
import model.CarritoModel.Carrito;
import model.CarritoModel.CarritoItem;
import model.CarritoModel.CarritoRepository;
import model.CompraModel.*;
import model.ProductoModel.Producto;
import model.ProductoModel.ProductoRepository;
import model.UsuarioModel.Usuario;

/**
 * =====================================================================
 * CompraController — Capa CONTROL del módulo Compras, Pagos y Biblioteca.
 * ---------------------------------------------------------------------
 * Sprint 1: HU-05 Generar Compra · HU-09 Consultar Compras.
 * Sprint 2:
 *   • Consultar compras y facturas para AMBOS roles (estudiante = propias;
 *     administrador = todas las del sistema con filtro opcional por estado).
 *   • Procesar Pago Simulado con comprobante completo (método, banco,
 *     documento/teléfono y referencia de 6 a 12 dígitos).
 *   • Biblioteca Virtual del estudiante: listado y descarga de guías de
 *     estudio en PDF 1.4 generado en Java puro para compras PAGADAS.
 *
 * SOLID: SRP, DIP, OCP (notificaciones por evento tras el commit).
 * =====================================================================
 */
@RestController
@RequestMapping("/api/compras")
public class CompraController {

    private final CompraService compraService;
    private final SesionActiva sesionActiva;

    CompraController(CompraService compraService, SesionActiva sesionActiva) {
        this.compraService = compraService;
        this.sesionActiva = sesionActiva;
    }

    /** GET /api/compras/resumen — HU-05 paso 1 (solo ESTUDIANTE). */
    @GetMapping("/resumen")
    ResumenCompraResponse resumen(HttpSession sesion) {
        return compraService.resumen(sesionActiva.exigirEstudiante(sesion));
    }

    /** POST /api/compras — HU-05 paso 3 (solo ESTUDIANTE, tras confirmación explícita). */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    RespuestaApi<CompraResponse> generar(HttpSession sesion) {
        CompraResponse orden = compraService.generar(sesionActiva.exigirEstudiante(sesion));
        return new RespuestaApi<>("Orden generada - N° " + orden.numeroOrden(), orden);
    }

    /**
     * GET /api/compras[?estado=PAGADA] — HU-09 + Sprint 2.
     *  • ESTUDIANTE: devuelve únicamente sus propias órdenes.
     *  • ADMINISTRADOR: devuelve todas las órdenes del sistema (filtrables por estado).
     */
    @GetMapping
    List<CompraResponse> historial(@RequestParam(required = false) String estado, HttpSession sesion) {
        Usuario actual = sesionActiva.usuarioActual(sesion);
        if (actual.esAdministrador()) {
            return compraService.listarTodas(parsearEstado(estado));
        }
        return compraService.historial(actual.getId());
    }

    /**
     * GET /api/compras/{id}/factura — Factura de una orden.
     *  • ESTUDIANTE: solo si la orden le pertenece (404 si no existe o es ajena).
     *  • ADMINISTRADOR: cualquier orden existente (404 solo si no existe).
     */
    @GetMapping("/{id}/factura")
    FacturaResponse factura(@PathVariable Long id, HttpSession sesion) {
        Usuario actual = sesionActiva.usuarioActual(sesion);
        if (actual.esAdministrador()) {
            return compraService.facturaAdmin(id);
        }
        return compraService.factura(actual.getId(), id);
    }

    /**
     * POST /api/compras/{id}/pago-simulado (y alias /{id}/pago) — Sprint 2.
     * Registra el pago simulado con método, banco, documento y referencia (solo ESTUDIANTE dueño).
     */
    @PostMapping({"/{id}/pago-simulado", "/{id}/pago"})
    RespuestaApi<FacturaResponse> pagoSimulado(@PathVariable Long id,
                                               @Valid @RequestBody ProcesarPagoRequest req,
                                               HttpSession sesion) {
        FacturaResponse f = compraService.registrarPagoSimulado(sesionActiva.exigirEstudiante(sesion), id, req);
        return new RespuestaApi<>("Pago registrado (" + f.metodoPagoEtiqueta() + " · Ref. "
                + f.referenciaPago() + "). La orden " + f.numeroOrden() + " quedó como Pagada.", f);
    }

    /** GET /api/compras/biblioteca — Sprint 2: recursos digitales desbloqueados (solo ESTUDIANTE). */
    @GetMapping("/biblioteca")
    List<RecursoBibliotecaResponse> biblioteca(HttpSession sesion) {
        return compraService.listarBiblioteca(sesionActiva.exigirEstudiante(sesion));
    }

    /**
     * GET /api/compras/biblioteca/{compraId}/items/{detalleId}/descargar — Sprint 2.
     * Genera y descarga el PDF 1.4 de la guía académica asociada a un ítem pagado.
     */
    @GetMapping("/biblioteca/{compraId}/items/{detalleId}/descargar")
    ResponseEntity<byte[]> descargarRecurso(@PathVariable Long compraId,
                                            @PathVariable Long detalleId,
                                            HttpSession sesion) {
        ArchivoPdf pdf = compraService.descargarRecursoBiblioteca(
                sesionActiva.exigirEstudiante(sesion), compraId, detalleId);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(ContentDisposition.attachment().filename(pdf.nombreArchivo()).build());
        headers.setContentLength(pdf.contenido().length);
        return new ResponseEntity<>(pdf.contenido(), headers, HttpStatus.OK);
    }

    private static EstadoCompra parsearEstado(String estado) {
        if (estado == null || estado.isBlank()) return null;
        try {
            return EstadoCompra.valueOf(estado.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new NegocioException(HttpStatus.BAD_REQUEST,
                    "Estado inválido. Use PENDIENTE_PAGO, PAGADA o CANCELADA.");
        }
    }
}

/** Contenedor interno del binario PDF generado y su nombre de archivo. */
record ArchivoPdf(String nombreArchivo, byte[] contenido) { }

// =====================================================================
// Servicio
// =====================================================================

/** Contrato de negocio de compras, pagos y biblioteca virtual. */
interface CompraService {
    ResumenCompraResponse resumen(Long usuarioId);
    CompraResponse generar(Long usuarioId);
    List<CompraResponse> historial(Long usuarioId);
    List<CompraResponse> listarTodas(EstadoCompra estado);
    FacturaResponse factura(Long usuarioId, Long compraId);
    FacturaResponse facturaAdmin(Long compraId);
    FacturaResponse registrarPagoSimulado(Long usuarioId, Long compraId, ProcesarPagoRequest req);
    List<RecursoBibliotecaResponse> listarBiblioteca(Long usuarioId);
    ArchivoPdf descargarRecursoBiblioteca(Long usuarioId, Long compraId, Long detalleId);
}

@Service
class CompraServiceImpl implements CompraService {

    static final String CARRITO_VACIO = "No hay productos en el carrito";

    private final CompraRepository compras;
    private final CarritoRepository carritos;
    private final ProductoRepository productos;
    private final ApplicationEventPublisher eventos;

    CompraServiceImpl(CompraRepository compras, CarritoRepository carritos,
                      ProductoRepository productos, ApplicationEventPublisher eventos) {
        this.compras = compras;
        this.carritos = carritos;
        this.productos = productos;
        this.eventos = eventos;
    }

    /**
     * Construye el resumen con los precios VIGENTES del catálogo.
     * @return carritoVacio=true + mensaje si no hay ítems (la vista detiene el flujo)
     */
    @Override
    @Transactional(readOnly = true)
    public ResumenCompraResponse resumen(Long usuarioId) {
        Carrito carrito = carritos.buscarPorUsuario(usuarioId).orElse(null);
        if (carrito == null || carrito.getItems().isEmpty()) {
            return new ResumenCompraResponse(true, CARRITO_VACIO, List.of(), BigDecimal.ZERO, "Bs.");
        }
        List<DetalleResponse> detalles = carrito.getItems().stream()
                .map(i -> new DetalleResponse(i.getProducto().getId(), i.getProducto().getCodigo(),
                        i.getProducto().getNombre(), i.getCantidad(), i.getProducto().getPrecio(), i.subtotal()))
                .toList();
        return new ResumenCompraResponse(false, "Revise su pedido antes de generar la orden.",
                detalles, carrito.total(), "Bs.");
    }

    /**
     * Registra la orden de forma ATÓMICA (todo o nada en una transacción):
     *  1) Bloquea (SELECT ... FOR UPDATE) los productos del carrito ANTES de
     *     leerlos, para que dos compras simultáneas no vendan la misma unidad.
     *  2) Verifica stock de cada ítem; al primer faltante aborta con 409.
     *  3) Crea la orden PENDIENTE_PAGO copiando código, nombre y precios, y descuenta inventario.
     *  4) Vacía el carrito y publica CompraRegistradaEvent (correo post-commit).
     */
    @Override
    @Transactional
    public CompraResponse generar(Long usuarioId) {
        List<Long> ids = carritos.idsDeProductosEnCarrito(usuarioId);
        if (ids.isEmpty()) {
            throw new NegocioException(HttpStatus.BAD_REQUEST, CARRITO_VACIO);
        }
        productos.bloquearPorIds(ids);

        Carrito carrito = carritos.buscarPorUsuario(usuarioId)
                .orElseThrow(() -> new NegocioException(HttpStatus.BAD_REQUEST, CARRITO_VACIO));

        for (CarritoItem item : carrito.getItems()) {
            Producto p = item.getProducto();
            if (!p.tieneStock(item.getCantidad())) {
                throw new NegocioException(HttpStatus.CONFLICT,
                        "Stock insuficiente en el producto " + p.getNombre(),
                        Map.of("stockActual", p.getStock()));
            }
        }

        Compra compra = new Compra(carrito.getUsuario());
        for (CarritoItem item : carrito.getItems()) {
            compra.agregarDetalle(item.getProducto(), item.getCantidad());
            item.getProducto().descontarStock(item.getCantidad());
        }
        compras.saveAndFlush(compra);
        compra.asignarNumeroOrden();

        carrito.vaciar();
        CompraResponse respuesta = CompraResponse.desde(compra);
        eventos.publishEvent(new CompraRegistradaEvent(carrito.getUsuario().getCorreo(),
                carrito.getUsuario().getNombre(), compra.getNumeroOrden(), compra.getTotal(), respuesta.detalles()));
        return respuesta;
    }

    /** HU-09: solo las órdenes del estudiante autenticado. */
    @Override
    @Transactional(readOnly = true)
    public List<CompraResponse> historial(Long usuarioId) {
        return compras.historialDeUsuario(usuarioId).stream().map(CompraResponse::desde).toList();
    }

    /** Sprint 2: todas las órdenes del sistema para el ADMINISTRADOR. */
    @Override
    @Transactional(readOnly = true)
    public List<CompraResponse> listarTodas(EstadoCompra estado) {
        return compras.listarTodas(estado).stream().map(CompraResponse::desde).toList();
    }

    /** Factura de una orden propia del estudiante (404 si no existe o es ajena). */
    @Override
    @Transactional(readOnly = true)
    public FacturaResponse factura(Long usuarioId, Long compraId) {
        return FacturaResponse.desde(obtenerPropia(usuarioId, compraId));
    }

    /** Factura de cualquier orden para el ADMINISTRADOR (404 si no existe). */
    @Override
    @Transactional(readOnly = true)
    public FacturaResponse facturaAdmin(Long compraId) {
        Compra c = compras.buscarConDetalle(compraId)
                .orElseThrow(() -> new NegocioException(HttpStatus.NOT_FOUND, "La orden solicitada no existe."));
        return FacturaResponse.desde(c);
    }

    /**
     * Sprint 2 — Procesar Pago Simulado con datos verificables.
     * Solo se paga una orden propia en estado PENDIENTE_PAGO (409 si ya fue pagada/cancelada).
     */
    @Override
    @Transactional
    public FacturaResponse registrarPagoSimulado(Long usuarioId, Long compraId, ProcesarPagoRequest req) {
        Compra compra = obtenerPropia(usuarioId, compraId);
        try {
            compra.registrarPagoSimulado(req.metodoPago(), req.bancoOrigen(),
                    req.documentoPago(), req.referenciaPago());
        } catch (IllegalStateException ex) {
            throw new NegocioException(HttpStatus.CONFLICT, ex.getMessage());
        }
        compras.save(compra);
        eventos.publishEvent(new CompraPagadaEvent(
                compra.getUsuario().getCorreo(), compra.getUsuario().getNombre(),
                compra.getNumeroOrden(), compra.getTotal(),
                compra.getMetodoPago().etiqueta(), compra.getBancoOrigen(), compra.getReferenciaPago()));
        return FacturaResponse.desde(compra);
    }

    /** Sprint 2 — Recursos digitales desbloqueados por el estudiante en órdenes PAGADAS. */
    @Override
    @Transactional(readOnly = true)
    public List<RecursoBibliotecaResponse> listarBiblioteca(Long usuarioId) {
        List<RecursoBibliotecaResponse> recursos = new ArrayList<>();
        for (Compra c : compras.pagadasDeUsuario(usuarioId)) {
            LocalDateTime fechaPago = c.getFechaPago() != null ? c.getFechaPago() : c.getFecha();
            for (CompraDetalle d : c.getDetalles()) {
                String codigo = d.codigoEfectivo();
                Long prodId = d.getProducto() != null ? d.getProducto().getId() : null;
                recursos.add(new RecursoBibliotecaResponse(
                        c.getId(), d.getId(), c.getNumeroOrden(), fechaPago,
                        prodId, codigo, d.nombreEfectivo(), nombreArchivoPdf(codigo, d.getId())));
            }
        }
        return recursos;
    }

    /**
     * Sprint 2 — Genera el PDF 1.4 de un material digital de la Biblioteca Virtual.
     *  • 404 si la compra no existe o no pertenece al estudiante.
     *  • 409 si la compra aún no está PAGADA.
     *  • 404 si el detalleId no pertenece a esa compra.
     */
    @Override
    @Transactional(readOnly = true)
    public ArchivoPdf descargarRecursoBiblioteca(Long usuarioId, Long compraId, Long detalleId) {
        Compra compra = obtenerPropia(usuarioId, compraId);
        if (compra.getEstado() != EstadoCompra.PAGADA) {
            throw new NegocioException(HttpStatus.CONFLICT,
                    "Solo puedes descargar materiales de órdenes que ya hayan sido pagadas.");
        }
        CompraDetalle detalle = compra.getDetalles().stream()
                .filter(d -> d.getId().equals(detalleId))
                .findFirst()
                .orElseThrow(() -> new NegocioException(HttpStatus.NOT_FOUND,
                        "El recurso solicitado no pertenece a esta orden."));

        String codigo = detalle.codigoEfectivo();
        String archivo = nombreArchivoPdf(codigo, detalle.getId());
        byte[] pdf = GeneradorPdfBiblioteca.generar(compra, detalle);
        return new ArchivoPdf(archivo, pdf);
    }

    private Compra obtenerPropia(Long usuarioId, Long compraId) {
        return compras.buscarDeUsuario(compraId, usuarioId)
                .orElseThrow(() -> new NegocioException(HttpStatus.NOT_FOUND, "La orden solicitada no existe."));
    }

    static String nombreArchivoPdf(String codigo, Long detalleId) {
        String limpio = codigo == null ? "" : codigo.replaceAll("[^A-Za-z0-9_-]", "");
        if (limpio.isEmpty()) limpio = "ITEM-" + detalleId;
        return "CampusMarket-Guia-" + limpio + ".pdf";
    }
}

// =====================================================================
// Generador nativo de PDF 1.4 en Java puro (sin librerías externas)
// =====================================================================

/**
 * Construye un documento PDF 1.4 estándar de una página A4 (595 × 842 pt)
 * usando fuentes Type1 integradas en todo visor PDF (Helvetica / Helvetica-Bold)
 * con codificación WinAnsiEncoding. Los acentos y caracteres en español se
 * escriben como secuencias octales ASCII (\341 = á, \361 = ñ, etc.) para que
 * los conteos de bytes de stream y tabla xref sean exactos en cualquier plataforma.
 */
final class GeneradorPdfBiblioteca {

    private static final DateTimeFormatter FMT_FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private GeneradorPdfBiblioteca() { }

    static byte[] generar(Compra compra, CompraDetalle detalle) {
        String codigo = detalle.codigoEfectivo();
        String producto = detalle.nombreEfectivo();
        String orden = compra.getNumeroOrden() != null ? compra.getNumeroOrden() : ("#" + compra.getId());
        String estudiante = compra.getUsuario().getNombre();
        String correo = compra.getUsuario().getCorreo();
        LocalDateTime momentoPago = compra.getFechaPago() != null ? compra.getFechaPago() : compra.getFecha();
        String fechaPago = momentoPago.format(FMT_FECHA);
        String metodo = compra.getMetodoPago() != null ? compra.getMetodoPago().etiqueta() : "Pago verificado";
        String referencia = compra.getReferenciaPago() != null ? compra.getReferenciaPago() : "N/A";

        StringBuilder cs = new StringBuilder(2048);

        // Franja institucional superior (azul UCAB #1E3A8A) + línea ámbar (#FBBF24)
        cs.append("0.118 0.227 0.541 rg 40 742 515 64 re f\n");
        cs.append("0.984 0.749 0.141 rg 40 738 515 4 re f\n");
        escribirTexto(cs, "F2", 18, 56, 778, "1 1 1", "CampusMarket UCAB - Biblioteca Virtual");
        escribirTexto(cs, "F1", 10, 56, 756, "0.86 0.90 1", "Material digital complementario y ficha de estudio verificada");

        // Recuadro de metadatos de la adquisición
        cs.append("0.957 0.965 0.984 rg 40 584 515 138 re f\n");
        cs.append("0.82 0.85 0.91 RG 1 w 40 584 515 138 re S\n");

        int y = 700;
        for (String linea : envolver("Recurso / Producto: " + producto, 76)) {
            escribirTexto(cs, "F2", 12, 54, y, "0.06 0.10 0.20", linea);
            y -= 16;
        }
        escribirTexto(cs, "F1", 10, 54, y - 2, "0.20 0.26 0.36",
                "Código de catálogo: " + codigo + "   |   Unidades adquiridas: " + detalle.getCantidad());
        escribirTexto(cs, "F1", 10, 54, y - 18, "0.20 0.26 0.36",
                "Número de orden: " + orden + "   |   Fecha de pago: " + fechaPago);
        escribirTexto(cs, "F1", 10, 54, y - 34, "0.20 0.26 0.36",
                "Comprobante: " + metodo + " (Ref. " + referencia + ")   |   Subtotal: Bs. " + detalle.getSubtotal());
        escribirTexto(cs, "F1", 10, 54, y - 50, "0.20 0.26 0.36",
                "Licencia estudiantil asignada a: " + truncar(estudiante, 42) + " <" + truncar(correo, 40) + ">");

        // Cuerpo de la guía de estudio en español
        int cy = 548;
        cy = seccion(cs, cy, "1. Propósito de esta guía académica", List.of(
                "Este documento digital forma parte de la Biblioteca Virtual de CampusMarket (UCAB) y se",
                "desbloquea automáticamente tras confirmar el pago de tu orden de compra. Su objetivo es",
                "acompañar el aprovechamiento académico del insumo o material adquirido durante el semestre."
        ));

        cy = seccion(cs, cy - 10, "2. Recomendaciones de estudio y uso práctico", List.of(
                "- Organiza tus sesiones de estudio en bloques enfocados de 45 minutos con pausas activas.",
                "- Registra un índice de temas clave, fórmulas o conceptos asociados a: " + truncar(producto, 45) + ".",
                "- Contrasta tus apuntes con la bibliografía oficial de tu cátedra en la UCAB.",
                "- Conserva el código " + codigo + " y la orden " + orden + " como respaldo de tu adquisición."
        ));

        cy = seccion(cs, cy - 10, "3. Lista de verificación para evaluaciones y prácticas", List.of(
                "[ ] Revisar objetivos del tema antes de cada clase o práctica de laboratorio.",
                "[ ] Preparar con antelación los materiales e insumos requeridos por la asignatura.",
                "[ ] Sintetizar dudas puntuales para consultarlas en horas de asesoría docente.",
                "[ ] Evaluar el producto en CampusMarket dejando tu reseña verificada para otros ucabistas."
        ));

        // Pie de página
        cs.append("0.85 0.88 0.93 RG 0.8 w 40 72 m 555 72 l S\n");
        escribirTexto(cs, "F1", 9, 40, 56, "0.40 0.45 0.55",
                "CampusMarket · Universidad Católica Andrés Bello (Gran Caracas) · Documento generado electrónicamente.");
        escribirTexto(cs, "F1", 9, 40, 42, "0.40 0.45 0.55",
                "Orden verificada " + orden + " · Uso académico personal de " + truncar(correo, 55));

        byte[] streamBytes = ascii(cs.toString());
        return ensamblarPdf(streamBytes);
    }

    private static int seccion(StringBuilder cs, int y, String titulo, List<String> parrafos) {
        escribirTexto(cs, "F2", 12, 40, y, "0.118 0.227 0.541", titulo);
        int cursor = y - 18;
        for (String p : parrafos) {
            for (String linea : envolver(p, 88)) {
                escribirTexto(cs, "F1", 10, 46, cursor, "0.15 0.20 0.30", linea);
                cursor -= 15;
            }
        }
        return cursor;
    }

    private static void escribirTexto(StringBuilder cs, String fuente, int tamano, int x, int y,
                                      String rgb, String texto) {
        cs.append("BT /").append(fuente).append(' ').append(tamano).append(" Tf ")
          .append(rgb).append(" rg ")
          .append(x).append(' ').append(y).append(" Td (")
          .append(escaparPdf(texto)).append(") Tj ET\n");
    }

    private static List<String> envolver(String texto, int maxCols) {
        List<String> lineas = new ArrayList<>();
        if (texto == null || texto.isBlank()) return List.of("");
        String[] palabras = texto.trim().split("\\s+");
        StringBuilder actual = new StringBuilder();
        for (String palabra : palabras) {
            if (actual.length() == 0) {
                actual.append(palabra);
            } else if (actual.length() + 1 + palabra.length() <= maxCols) {
                actual.append(' ').append(palabra);
            } else {
                lineas.add(actual.toString());
                actual.setLength(0);
                actual.append(palabra);
            }
        }
        if (actual.length() > 0) lineas.add(actual.toString());
        return lineas;
    }

    private static String truncar(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }

    /**
     * Escapa un texto para un literal PDF (...) usando secuencias octales WinAnsi
     * en caracteres latinos (acentos, ñ, ¿, ¡, ·, °), garantizando salida 100% ASCII.
     */
    private static String escaparPdf(String texto) {
        if (texto == null) return "";
        String normalizado = texto
                .replace('—', '-')
                .replace('–', '-')
                .replace('“', '"')
                .replace('”', '"')
                .replace('’', '\'')
                .replace('•', '-');
        StringBuilder sb = new StringBuilder(normalizado.length() + 16);
        for (int i = 0; i < normalizado.length(); i++) {
            char c = normalizado.charAt(i);
            if (c == '\\') sb.append("\\\\");
            else if (c == '(') sb.append("\\(");
            else if (c == ')') sb.append("\\)");
            else if (c >= 32 && c <= 126) sb.append(c);
            else if (c >= 160 && c <= 255) sb.append(String.format(Locale.ROOT, "\\%03o", (int) c));
            else sb.append('?');
        }
        return sb.toString();
    }

    private static byte[] ensamblarPdf(byte[] contenidoPagina) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(contenidoPagina.length + 1024);
        int[] offsets = new int[7]; // índices 1..6

        escribir(out, "%PDF-1.4\n");

        offsets[1] = out.size();
        escribir(out, "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");

        offsets[2] = out.size();
        escribir(out, "2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n");

        offsets[3] = out.size();
        escribir(out, "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] "
                + "/Resources << /Font << /F1 4 0 R /F2 5 0 R >> >> /Contents 6 0 R >>\nendobj\n");

        offsets[4] = out.size();
        escribir(out, "4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>\nendobj\n");

        offsets[5] = out.size();
        escribir(out, "5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>\nendobj\n");

        offsets[6] = out.size();
        escribir(out, "6 0 obj\n<< /Length " + contenidoPagina.length + " >>\nstream\n");
        out.writeBytes(contenidoPagina);
        escribir(out, "\nendstream\nendobj\n");

        int xrefOffset = out.size();
        escribir(out, "xref\n0 7\n");
        escribir(out, "0000000000 65535 f \n");
        for (int i = 1; i <= 6; i++) {
            escribir(out, String.format(Locale.ROOT, "%010d 00000 n \n", offsets[i]));
        }
        escribir(out, "trailer\n<< /Size 7 /Root 1 0 R >>\nstartxref\n" + xrefOffset + "\n%%EOF\n");
        return out.toByteArray();
    }

    private static void escribir(ByteArrayOutputStream out, String s) {
        out.writeBytes(ascii(s));
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }
}
