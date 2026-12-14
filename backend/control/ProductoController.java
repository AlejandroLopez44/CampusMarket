package control;

import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

import control.CampusMarketApplication.RespuestaApi;
import model.ProductoModel;
import model.ProductoModel.*;

/**
 * =====================================================================
 * ProductoController — Capa CONTROL del módulo Producto.
 * ---------------------------------------------------------------------
 * HU-06 Consultar Producto · HU-03 Agregar Producto (Administrador).
 *
 * Flujo HU-03 (diagrama "Registro de nuevo producto", corregido):
 *   Formulario → [OK] → POST /validacion (valida datos + verifica que el
 *   código no exista, SIN guardar) → la vista pide confirmación →
 *   POST /api/productos (re-valida y persiste) → mensaje de éxito →
 *   el admin confirma lectura. [Cancelar] en cualquier paso = salir.
 *
 * SOLID: SRP (servicio ≠ adaptador HTTP), DIP (dependencia de interfaces),
 * ISP (ProductoService expone solo lo que necesitan sus clientes).
 * =====================================================================
 */
@RestController
@RequestMapping("/api/productos")
public class ProductoController {

    private final ProductoService productoService;
    private final SesionActiva sesionActiva;

    ProductoController(ProductoService productoService, SesionActiva sesionActiva) {
        this.productoService = productoService;
        this.sesionActiva = sesionActiva;
    }

    /**
     * GET /api/productos?q=texto&categoria=Papelería — HU-06 catálogo.
     * Ambos filtros son opcionales. Público (no requiere sesión).
     */
    @GetMapping
    List<ProductoResponse> catalogo(@RequestParam(required = false) String q,
                                    @RequestParam(required = false) String categoria) {
        return productoService.buscar(q, categoria);
    }

    /** GET /api/productos/{id} — HU-06 detalle con stock y precio en Bs. */
    @GetMapping("/{id}")
    ProductoResponse detalle(@PathVariable Long id) {
        return productoService.detalle(id);
    }

    /**
     * POST /api/productos/validacion — HU-03, paso previo a la confirmación.
     * Verifica reglas y unicidad del código pero NO persiste nada.
     */
    @PostMapping("/validacion")
    RespuestaApi<ProductoRequest> validar(@Valid @RequestBody ProductoRequest req, HttpSession sesion) {
        sesionActiva.exigirAdministrador(sesion);
        productoService.validarNuevo(req);
        return new RespuestaApi<>("Datos válidos. Confirme para registrar el producto en el catálogo.", req);
    }

    /**
     * POST /api/productos — HU-03, persistencia tras la confirmación del admin.
     * @return 201 + mensaje de éxito + producto creado
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    RespuestaApi<ProductoResponse> registrar(@Valid @RequestBody ProductoRequest req, HttpSession sesion) {
        sesionActiva.exigirAdministrador(sesion);
        ProductoResponse creado = productoService.registrar(req);
        return new RespuestaApi<>("¡Producto \"" + creado.nombre() + "\" registrado con éxito!", creado);
    }

    /**
     * PUT /api/productos/{id} — Sprint 2, Modificar Producto (solo ADMINISTRADOR).
     * 404 si no existe · 409 si el código ya pertenece a otro producto.
     */
    @PutMapping("/{id}")
    RespuestaApi<ProductoResponse> actualizar(@PathVariable Long id, @Valid @RequestBody ProductoRequest req,
                                              HttpSession sesion) {
        sesionActiva.exigirAdministrador(sesion);
        ProductoResponse p = productoService.actualizar(id, req);
        return new RespuestaApi<>("Producto \"" + p.nombre() + "\" actualizado con éxito.", p);
    }

    /**
     * DELETE /api/productos/{id} — Sprint 2, Eliminar Producto (solo ADMINISTRADOR).
     * Borrado FÍSICO: se quita de carritos y reseñas; el historial de compras
     * conserva su copia (código y nombre) con producto_id = NULL.
     */
    @DeleteMapping("/{id}")
    RespuestaApi<Void> eliminar(@PathVariable Long id, HttpSession sesion) {
        sesionActiva.exigirAdministrador(sesion);
        String nombre = productoService.eliminar(id);
        return new RespuestaApi<>("Producto \"" + nombre + "\" eliminado del catálogo. "
                + "Las compras anteriores conservan su registro histórico.", null);
    }
}

// =====================================================================
// Servicio
// =====================================================================

/** Contrato de negocio del catálogo. */
interface ProductoService {
    List<ProductoResponse> buscar(String texto, String categoria);
    ProductoResponse detalle(Long id);
    /** Valida un producto nuevo sin guardarlo. Lanza NegocioException si no es válido. */
    void validarNuevo(ProductoRequest req);
    ProductoResponse registrar(ProductoRequest req);
    /** Modifica todos los campos de un producto existente. */
    ProductoResponse actualizar(Long id, ProductoRequest req);
    /** Borrado físico. @return nombre del producto eliminado */
    String eliminar(Long id);
    /** Uso interno de otros servicios (carrito, reseñas): entidad o 404. */
    Producto obtenerEntidad(Long id);
}

@Service
class ProductoServiceImpl implements ProductoService {

    private final ProductoRepository productos;

    ProductoServiceImpl(ProductoRepository productos) {
        this.productos = productos;
    }

    /**
     * Búsqueda del catálogo. Cadenas vacías se convierten en null para que
     * la consulta ignore ese filtro.
     */
    @Override
    @Transactional(readOnly = true)
    public List<ProductoResponse> buscar(String texto, String categoria) {
        return productos.buscar(vacioANull(texto), vacioANull(categoria))
                .stream().map(ProductoResponse::desde).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ProductoResponse detalle(Long id) {
        return ProductoResponse.desde(obtenerEntidad(id));
    }

    /**
     * Reglas HU-03 que requieren la BD. Las de formato (precio > 0, stock ≥ 0,
     * imagen obligatoria) ya las garantizó @Valid sobre ProductoRequest.
     * Se repite precio/stock como defensa por si el servicio se invoca sin @Valid.
     */
    @Override
    @Transactional(readOnly = true)
    public void validarNuevo(ProductoRequest req) {
        validarReglas(req);
        if (productos.existsByCodigoIgnoreCase(req.codigo().trim())) {
            // Rama "[el producto existe]" del diagrama → criterio 1: alerta de "producto duplicado".
            throw new NegocioException(HttpStatus.CONFLICT,
                    "Producto duplicado: el código " + req.codigo().trim().toUpperCase() + " ya existe en el catálogo.");
        }
    }

    /**
     * Reglas comunes a crear y modificar. Las de formato ya las garantizó @Valid;
     * se repiten precio/stock como defensa y se valida la categoría contra el catálogo
     * (400 con el error por campo, en lugar de un 409 de la BD).
     */
    private static void validarReglas(ProductoRequest req) {
        if (req.precio() == null || req.precio().signum() <= 0) {
            throw new NegocioException(HttpStatus.BAD_REQUEST, "El precio debe ser mayor a 0 Bs.");
        }
        if (req.stock() == null || req.stock() < 0) {
            throw new NegocioException(HttpStatus.BAD_REQUEST, "El stock no puede ser menor a 0.");
        }
        if (req.categoria() == null || !ProductoModel.CATEGORIAS.contains(req.categoria().trim())) {
            String msg = "Categoría inválida. Use una de: " + String.join(", ", ProductoModel.CATEGORIAS) + ".";
            throw new NegocioException(HttpStatus.BAD_REQUEST, msg, Map.of("errores", Map.of("categoria", msg)));
        }
    }

    /**
     * Persiste el producto. Vuelve a validar dentro de la MISMA transacción
     * (otro admin pudo registrar el mismo código entre validar y confirmar);
     * el UNIQUE de la BD es la última barrera.
     */
    @Override
    @Transactional
    public ProductoResponse registrar(ProductoRequest req) {
        validarNuevo(req);
        Producto p = new Producto();
        aplicar(p, req);
        return ProductoResponse.desde(productos.save(p));
    }

    /** Sprint 2: modifica un producto. 404 si no existe; 409 si el código es de otro producto. */
    @Override
    @Transactional
    public ProductoResponse actualizar(Long id, ProductoRequest req) {
        Producto p = obtenerEntidad(id);
        validarReglas(req);
        String codigo = req.codigo().trim();
        if (productos.existsByCodigoIgnoreCaseAndIdNot(codigo, id)) {
            throw new NegocioException(HttpStatus.CONFLICT,
                    "Producto duplicado: el código " + codigo.toUpperCase() + " ya pertenece a otro producto.");
        }
        aplicar(p, req);
        return ProductoResponse.desde(productos.save(p));
    }

    /**
     * Sprint 2: borrado FÍSICO en una sola transacción.
     *  1) Desvincula los renglones de compra (producto_id = NULL; conservan su copia).
     *  2) Quita el producto de los carritos y elimina sus reseñas.
     *  3) DELETE del producto.
     * Los pasos 1-2 también los cubre la BD (SET NULL / CASCADE); hacerlos aquí
     * evita que Hibernate tenga entidades obsoletas en su caché.
     */
    @Override
    @Transactional
    public String eliminar(Long id) {
        String nombre = obtenerEntidad(id).getNombre(); // 404 si no existe
        productos.desvincularDeCompras(id);
        productos.eliminarDeCarritos(id);
        productos.eliminarResenas(id);
        productos.eliminarPorId(id);
        return nombre;
    }

    /** Copia los datos del formulario a la entidad (normalizando textos). */
    private static void aplicar(Producto p, ProductoRequest req) {
        p.setCodigo(req.codigo().trim().toUpperCase());
        p.setNombre(req.nombre().trim());
        p.setDescripcion(vacioANull(req.descripcion()));
        p.setCategoria(req.categoria().trim());
        p.setPrecio(req.precio());
        p.setStock(req.stock());
        p.setImagenUrl(req.imagenUrl().trim());
    }

    @Override
    @Transactional(readOnly = true)
    public Producto obtenerEntidad(Long id) {
        return productos.findById(id)
                .orElseThrow(() -> new NegocioException(HttpStatus.NOT_FOUND, "El producto solicitado no existe."));
    }

    private static String vacioANull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
