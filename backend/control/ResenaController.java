package control;

import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import control.CampusMarketApplication.RespuestaApi;
import model.CompraModel.CompraRepository;
import model.ProductoModel.Producto;
import model.ResenaModel;
import model.ResenaModel.*;
import model.UsuarioModel.Usuario;
import model.UsuarioModel.UsuarioRepository;

/**
 * =====================================================================
 * ResenaController — Capa CONTROL del módulo Reseñas.
 * ---------------------------------------------------------------------
 * Sprint 1: HU-01 Consultar Reseña · HU-10 Insertar Reseña.
 * Sprint 2:
 *   • Exige que la compra del producto esté en estado PAGADA para reseñar.
 *   • PUT /{resenaId}: modificar reseña propia (solo ESTUDIANTE autor).
 *   • DELETE /{resenaId}: eliminar reseña (ESTUDIANTE autor o ADMINISTRADOR).
 *
 * SOLID: SRP, DIP (repositorios como interfaces).
 * =====================================================================
 */
@RestController
@RequestMapping("/api/productos/{productoId}/resenas")
public class ResenaController {

    private final ResenaService resenaService;
    private final SesionActiva sesionActiva;

    ResenaController(ResenaService resenaService, SesionActiva sesionActiva) {
        this.resenaService = resenaService;
        this.sesionActiva = sesionActiva;
    }

    /** GET /api/productos/{productoId}/resenas — HU-01 (público). */
    @GetMapping
    ListaResenasResponse consultar(@PathVariable Long productoId) {
        return resenaService.consultar(productoId);
    }

    /** POST /api/productos/{productoId}/resenas — HU-10 (solo estudiantes con compra PAGADA). */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    RespuestaApi<ResenaResponse> insertar(@PathVariable Long productoId,
                                          @Valid @RequestBody ResenaRequest req, HttpSession sesion) {
        ResenaResponse r = resenaService.insertar(sesionActiva.exigirEstudiante(sesion), productoId, req);
        return new RespuestaApi<>("¡Reseña publicada con éxito!", r);
    }

    /** PUT /api/productos/{productoId}/resenas/{resenaId} — Sprint 2 (solo ESTUDIANTE autor). */
    @PutMapping("/{resenaId}")
    RespuestaApi<ResenaResponse> actualizar(@PathVariable Long productoId,
                                            @PathVariable Long resenaId,
                                            @Valid @RequestBody ResenaRequest req,
                                            HttpSession sesion) {
        ResenaResponse r = resenaService.actualizar(sesionActiva.exigirEstudiante(sesion), productoId, resenaId, req);
        return new RespuestaApi<>("Tu reseña fue actualizada con éxito.", r);
    }

    /**
     * DELETE /api/productos/{productoId}/resenas/{resenaId} — Sprint 2.
     *  • ESTUDIANTE: solo puede eliminar su propia reseña (403 si es de otro).
     *  • ADMINISTRADOR: puede eliminar cualquier reseña (moderación).
     */
    @DeleteMapping("/{resenaId}")
    RespuestaApi<Void> eliminar(@PathVariable Long productoId,
                                @PathVariable Long resenaId,
                                HttpSession sesion) {
        Usuario actual = sesionActiva.usuarioActual(sesion);
        resenaService.eliminar(actual.getId(), actual.esAdministrador(), productoId, resenaId);
        String msg = actual.esAdministrador()
                ? "Reseña eliminada por moderación."
                : "Tu reseña fue eliminada con éxito.";
        return new RespuestaApi<>(msg, null);
    }
}

// =====================================================================
// Servicio
// =====================================================================

/** Contrato de negocio de reseñas. */
interface ResenaService {
    ListaResenasResponse consultar(Long productoId);
    ResenaResponse insertar(Long usuarioId, Long productoId, ResenaRequest req);
    ResenaResponse actualizar(Long usuarioId, Long productoId, Long resenaId, ResenaRequest req);
    void eliminar(Long usuarioId, boolean esAdmin, Long productoId, Long resenaId);
}

@Service
class ResenaServiceImpl implements ResenaService {

    private final ResenaRepository resenas;
    private final CompraRepository compras;
    private final UsuarioRepository usuarios;
    private final ProductoService productoService;

    ResenaServiceImpl(ResenaRepository resenas, CompraRepository compras,
                      UsuarioRepository usuarios, ProductoService productoService) {
        this.resenas = resenas;
        this.compras = compras;
        this.usuarios = usuarios;
        this.productoService = productoService;
    }

    /**
     * HU-01. Un producto inexistente responde 404; uno sin reseñas responde
     * 200 con lista vacía + mensaje (el estado vacío NO es un error).
     */
    @Override
    @Transactional(readOnly = true)
    public ListaResenasResponse consultar(Long productoId) {
        Producto p = productoService.obtenerEntidad(productoId);
        List<ResenaResponse> lista = resenas.buscarPorProducto(productoId)
                .stream().map(ResenaResponse::desde).toList();
        return new ListaResenasResponse(p.getId(), p.getNombre(), lista, lista.isEmpty(),
                lista.isEmpty() ? ResenaModel.MENSAJE_SIN_RESENAS : null);
    }

    /**
     * HU-10 + Sprint 2. Orden de validaciones:
     *  1) Texto no vacío y ≤ 500 caracteres (tras recortar espacios).
     *  2) El producto existe (404).
     *  3) El estudiante compró Y PAGÓ el producto (403).
     *  4) No existe ya una reseña suya para ese producto (409).
     */
    @Override
    @Transactional
    public ResenaResponse insertar(Long usuarioId, Long productoId, ResenaRequest req) {
        String texto = validarTexto(req.texto());
        Producto producto = productoService.obtenerEntidad(productoId);

        if (!compras.usuarioComproProducto(usuarioId, productoId)) {
            throw new NegocioException(HttpStatus.FORBIDDEN,
                    "Solo puedes reseñar productos que hayas comprado y pagado.");
        }
        if (resenas.existsByProductoIdAndUsuarioId(productoId, usuarioId)) {
            throw new NegocioException(HttpStatus.CONFLICT, "Ya registraste una reseña para este producto.");
        }

        Usuario autor = usuarios.findById(usuarioId)
                .orElseThrow(() -> new NegocioException(HttpStatus.UNAUTHORIZED, SesionActiva.SESION_INVALIDA));
        Resena r = new Resena(producto, autor, texto, req.calificacion());
        resenas.save(r);
        return ResenaResponse.desde(r);
    }

    /** Sprint 2 — Modifica una reseña existente del estudiante autor. */
    @Override
    @Transactional
    public ResenaResponse actualizar(Long usuarioId, Long productoId, Long resenaId, ResenaRequest req) {
        String texto = validarTexto(req.texto());
        Resena r = obtenerDeProducto(productoId, resenaId);
        if (!r.getUsuario().getId().equals(usuarioId)) {
            throw new NegocioException(HttpStatus.FORBIDDEN, "Solo puedes modificar tu propia reseña.");
        }
        r.actualizar(texto, req.calificacion());
        return ResenaResponse.desde(resenas.save(r));
    }

    /** Sprint 2 — Elimina físicamente una reseña (autor o administrador). */
    @Override
    @Transactional
    public void eliminar(Long usuarioId, boolean esAdmin, Long productoId, Long resenaId) {
        Resena r = obtenerDeProducto(productoId, resenaId);
        if (!esAdmin && !r.getUsuario().getId().equals(usuarioId)) {
            throw new NegocioException(HttpStatus.FORBIDDEN, "Solo puedes eliminar tu propia reseña.");
        }
        resenas.eliminarPorId(r.getId());
    }

    private Resena obtenerDeProducto(Long productoId, Long resenaId) {
        productoService.obtenerEntidad(productoId); // 404 claro si el producto no existe
        return resenas.buscarPorIdYProducto(resenaId, productoId)
                .orElseThrow(() -> new NegocioException(HttpStatus.NOT_FOUND,
                        "La reseña solicitada no existe para este producto."));
    }

    private static String validarTexto(String textoCrudo) {
        String texto = textoCrudo == null ? "" : textoCrudo.trim();
        if (texto.isEmpty() || texto.length() > ResenaModel.MAX_CARACTERES) {
            throw new NegocioException(HttpStatus.BAD_REQUEST,
                    "El comentario debe tener entre 1 y " + ResenaModel.MAX_CARACTERES + " caracteres.");
        }
        return texto;
    }
}
