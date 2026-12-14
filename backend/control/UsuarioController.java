package control;

import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Locale;

import control.CampusMarketApplication.RespuestaApi;
import model.UsuarioModel;
import model.UsuarioModel.*;

/**
 * =====================================================================
 * UsuarioController — Capa CONTROL del módulo Usuario.
 * ---------------------------------------------------------------------
 * Sprint 1: HU-07 Registro de Cuenta · HU-02 Consultar Perfil (+ login/logout).
 * Sprint 2: Modificar y Eliminar Perfil propio (ambos roles) y moderación de
 *           perfiles por el ADMINISTRADOR (listar, editar, eliminar).
 *
 * Este archivo contiene dos piezas con responsabilidades separadas (SRP):
 *   1. {@link UsuarioService} / {@link UsuarioServiceImpl}: reglas de negocio.
 *   2. {@link UsuarioController}: adaptador HTTP (rutas, códigos, sesión).
 *
 * SOLID:
 *   • DIP — el controlador depende de la interfaz UsuarioService; el
 *     servicio depende de UsuarioRepository y PasswordEncoder (interfaces).
 *   • OCP — el correo de bienvenida se dispara publicando un evento; añadir
 *     nuevas reacciones al registro no requiere modificar este servicio.
 * =====================================================================
 */
@RestController
@RequestMapping("/api/usuarios")
public class UsuarioController {

    /** Mensaje exacto exigido por la HU-02 ante fallo de base de datos. */
    static final String ERROR_PERFIL = "Error al cargar la información del perfil. Intente nuevamente";

    private final UsuarioService usuarioService;
    private final SesionActiva sesionActiva;

    /** Inyección por constructor: dependencias explícitas e inmutables. */
    UsuarioController(UsuarioService usuarioService, SesionActiva sesionActiva) {
        this.usuarioService = usuarioService;
        this.sesionActiva = sesionActiva;
    }

    /**
     * POST /api/usuarios/registro — HU-07.
     * @param req datos del formulario (validados con @Valid)
     * @return 201 + mensaje de bienvenida y el perfil creado
     */
    @PostMapping("/registro")
    @ResponseStatus(HttpStatus.CREATED)
    RespuestaApi<PerfilResponse> registrar(@Valid @RequestBody RegistroRequest req) {
        PerfilResponse perfil = usuarioService.registrar(req);
        return new RespuestaApi<>("¡Bienvenido, " + perfil.nombre() + "! Tu cuenta ha sido creada.", perfil);
    }

    /**
     * POST /api/usuarios/login — abre la sesión HTTP.
     * @return perfil del usuario autenticado (el navegador recibe la cookie JSESSIONID)
     */
    @PostMapping("/login")
    PerfilResponse login(@Valid @RequestBody LoginRequest req, HttpSession sesion) {
        PerfilResponse perfil = usuarioService.autenticar(req);
        sesionActiva.iniciar(sesion, perfil.id(), perfil.rol());
        return perfil;
    }

    /** POST /api/usuarios/logout — invalida la sesión actual. */
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpSession sesion) {
        sesionActiva.invalidar(sesion);
    }

    /**
     * GET /api/usuarios/perfil — HU-02 (solo lectura de la sesión activa).
     * Cualquier falla de acceso a la BD se traduce al mensaje exacto de la HU
     * con 503. Si la cuenta fue eliminada, la sesión se invalida y se responde 401.
     */
    @GetMapping("/perfil")
    PerfilResponse perfil(HttpSession sesion) {
        try {
            return usuarioService.consultarPerfil(sesionActiva.usuarioId(sesion));
        } catch (DataAccessException | TransactionException ex) {
            // TransactionException cubre el caso "BD caída" al abrir la transacción.
            throw new NegocioException(HttpStatus.SERVICE_UNAVAILABLE, ERROR_PERFIL);
        }
    }

    /** PUT /api/usuarios/perfil — Sprint 2: modifica nombre, teléfono y (opcional) contraseña propios. */
    @PutMapping("/perfil")
    RespuestaApi<PerfilResponse> actualizarPerfil(@Valid @RequestBody ActualizarPerfilRequest req, HttpSession sesion) {
        PerfilResponse perfil = usuarioService.actualizarPerfil(sesionActiva.usuarioId(sesion), req);
        sesionActiva.iniciar(sesion, perfil.id(), perfil.rol());
        return new RespuestaApi<>("Tu perfil se actualizó con éxito.", perfil);
    }

    /**
     * DELETE /api/usuarios/perfil — Sprint 2: elimina FÍSICAMENTE la cuenta propia
     * (confirmando la contraseña) y cierra la sesión.
     */
    @DeleteMapping("/perfil")
    RespuestaApi<Void> eliminarPerfil(@Valid @RequestBody EliminarPerfilRequest req, HttpSession sesion) {
        usuarioService.eliminarPerfil(sesionActiva.usuarioId(sesion), req);
        sesionActiva.invalidar(sesion);
        return new RespuestaApi<>("Tu cuenta fue eliminada. Gracias por usar CampusMarket.", null);
    }

    // ------------------------- Moderación (solo ADMINISTRADOR) -------------------------

    /** GET /api/usuarios — lista todos los usuarios (más recientes primero). */
    @GetMapping
    List<UsuarioAdminResponse> listar(HttpSession sesion) {
        sesionActiva.exigirAdministrador(sesion);
        return usuarioService.listar();
    }

    /** PUT /api/usuarios/{id} — edita nombre, teléfono y rol de un usuario. */
    @PutMapping("/{id}")
    RespuestaApi<UsuarioAdminResponse> actualizarUsuario(@PathVariable Long id,
                                                        @Valid @RequestBody AdminActualizarUsuarioRequest req,
                                                        HttpSession sesion) {
        sesionActiva.exigirAdministrador(sesion);
        UsuarioAdminResponse u = usuarioService.adminActualizar(id, req);
        return new RespuestaApi<>("Usuario \"" + u.nombre() + "\" actualizado con éxito.", u);
    }

    /** DELETE /api/usuarios/{id} — elimina FÍSICAMENTE a otro usuario (preservando sus compras históricas). */
    @DeleteMapping("/{id}")
    RespuestaApi<Void> eliminarUsuario(@PathVariable Long id, HttpSession sesion) {
        sesionActiva.exigirAdministrador(sesion);
        String nombre = usuarioService.adminEliminar(sesionActiva.usuarioId(sesion), id);
        return new RespuestaApi<>("Usuario \"" + nombre + "\" eliminado del sistema. "
                + "Las órdenes e ingresos asociados se conservan en el historial.", null);
    }
}

// =====================================================================
// Servicio (lógica de negocio)
// =====================================================================

/** Contrato de negocio del módulo Usuario. */
interface UsuarioService {
    /** Registra una cuenta UCAB nueva. @return perfil público creado */
    PerfilResponse registrar(RegistroRequest req);
    /** Valida credenciales. @return perfil si son correctas */
    PerfilResponse autenticar(LoginRequest req);
    /** Lee el perfil del usuario indicado (solo lectura). */
    PerfilResponse consultarPerfil(Long usuarioId);
    /** Modifica el perfil propio. */
    PerfilResponse actualizarPerfil(Long usuarioId, ActualizarPerfilRequest req);
    /** Elimina la cuenta propia (borrado físico). */
    void eliminarPerfil(Long usuarioId, EliminarPerfilRequest req);
    /** Moderación: todos los usuarios. */
    List<UsuarioAdminResponse> listar();
    /** Moderación: edita nombre, teléfono y rol. */
    UsuarioAdminResponse adminActualizar(Long id, AdminActualizarUsuarioRequest req);
    /** Moderación: borrado físico de otro usuario. @return nombre del usuario eliminado */
    String adminEliminar(Long adminId, Long id);
}

@Service
class UsuarioServiceImpl implements UsuarioService {

    private static final String ULTIMO_ADMIN =
            "No se puede dejar el sistema sin administradores: este es el último ADMINISTRADOR.";

    private final UsuarioRepository usuarios;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventos;

    UsuarioServiceImpl(UsuarioRepository usuarios, PasswordEncoder passwordEncoder,
                       ApplicationEventPublisher eventos) {
        this.usuarios = usuarios;
        this.passwordEncoder = passwordEncoder;
        this.eventos = eventos;
    }

    /**
     * Flujo HU-07:
     *  1) Normaliza el correo (trim + minúsculas) para evitar duplicados "Ana@" vs "ana@".
     *  2) Valida el dominio institucional @est.ucab.edu.ve (validación estricta).
     *  3) Verifica que el correo no esté registrado.
     *  4) Guarda la contraseña como hash BCrypt.
     *  5) Publica UsuarioRegistradoEvent → el correo de bienvenida se envía
     *     DESPUÉS del commit, sin que este servicio conozca al servicio de correo.
     */
    @Override
    @Transactional
    public PerfilResponse registrar(RegistroRequest req) {
        String correo = normalizarCorreo(req.correo());

        if (!correo.matches(UsuarioModel.REGEX_CORREO_UCAB)) {
            throw new NegocioException(HttpStatus.BAD_REQUEST,
                    "Solo se permiten correos institucionales " + UsuarioModel.DOMINIO_UCAB);
        }
        if (usuarios.existsByCorreo(correo)) {
            throw new NegocioException(HttpStatus.CONFLICT, "Ya existe una cuenta registrada con este correo.");
        }

        Usuario u = new Usuario();
        u.setNombre(req.nombre().trim());
        u.setCorreo(correo);
        u.setPasswordHash(passwordEncoder.encode(req.password()));
        u.setTelefono(validarTelefono(req.telefono()));
        u.setRol(Rol.ESTUDIANTE); // El registro público SIEMPRE crea estudiantes (seguridad)
        usuarios.save(u);

        eventos.publishEvent(new UsuarioRegistradoEvent(u.getNombre(), u.getCorreo()));
        return PerfilResponse.desde(u);
    }

    /**
     * Autenticación. Se usa el MISMO mensaje para "correo inexistente" y
     * "clave incorrecta" para no revelar qué cuentas existen.
     */
    @Override
    @Transactional(readOnly = true)
    public PerfilResponse autenticar(LoginRequest req) {
        return usuarios.findByCorreo(normalizarCorreo(req.correo()))
                .filter(u -> passwordEncoder.matches(req.password(), u.getPasswordHash()))
                .map(PerfilResponse::desde)
                .orElseThrow(() -> new NegocioException(HttpStatus.UNAUTHORIZED, "Correo o contraseña incorrectos."));
    }

    /** HU-02: lectura pura; readOnly optimiza la transacción en PostgreSQL. */
    @Override
    @Transactional(readOnly = true)
    public PerfilResponse consultarPerfil(Long usuarioId) {
        return PerfilResponse.desde(propio(usuarioId));
    }

    /**
     * Sprint 2 — Modificar Perfil. Correo y rol no cambian.
     * Si llega contraseña nueva: exige la actual correcta (400 si no coincide;
     * se usa 400 y no 401 para que el frontend no lo confunda con sesión vencida).
     */
    @Override
    @Transactional
    public PerfilResponse actualizarPerfil(Long usuarioId, ActualizarPerfilRequest req) {
        Usuario u = propio(usuarioId);
        u.setNombre(validarNombre(req.nombre()));
        u.setTelefono(validarTelefono(req.telefono()));

        String nueva = req.passwordNueva() == null ? "" : req.passwordNueva();
        if (!nueva.isBlank()) {
            verificarPasswordActual(u, req.passwordActual());
            if (nueva.length() < 8 || nueva.length() > 64) {
                throw new NegocioException(HttpStatus.BAD_REQUEST, "La contraseña nueva debe tener entre 8 y 64 caracteres.");
            }
            u.setPasswordHash(passwordEncoder.encode(nueva));
        }
        return PerfilResponse.desde(usuarios.save(u));
    }

    /** Sprint 2 — Eliminar Perfil propio: confirma contraseña, protege último admin y preserva compras. */
    @Override
    @Transactional
    public void eliminarPerfil(Long usuarioId, EliminarPerfilRequest req) {
        Usuario u = propio(usuarioId);
        verificarPasswordActual(u, req.passwordActual());
        protegerUltimoAdmin(u);
        eliminarFisicamentePreservandoCompras(u);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UsuarioAdminResponse> listar() {
        return usuarios.findAllByOrderByFechaRegistroDesc().stream().map(UsuarioAdminResponse::desde).toList();
    }

    /** Moderación: 404 si no existe; 409 si se le quitaría el rol al último administrador. */
    @Override
    @Transactional
    public UsuarioAdminResponse adminActualizar(Long id, AdminActualizarUsuarioRequest req) {
        Usuario u = existente(id);
        if (u.esAdministrador() && req.rol() != Rol.ADMINISTRADOR) {
            protegerUltimoAdmin(u);
        }
        u.setNombre(validarNombre(req.nombre()));
        u.setTelefono(validarTelefono(req.telefono()));
        u.setRol(req.rol());
        return UsuarioAdminResponse.desde(usuarios.save(u));
    }

    /** Moderación: no se puede borrar a sí mismo por esta vía ni al último administrador. */
    @Override
    @Transactional
    public String adminEliminar(Long adminId, Long id) {
        if (id.equals(adminId)) {
            throw new NegocioException(HttpStatus.CONFLICT,
                    "No puedes eliminar tu propia cuenta desde la moderación. Usa \"Mi perfil\".");
        }
        Usuario u = existente(id);
        protegerUltimoAdmin(u);
        String nombre = u.getNombre();
        eliminarFisicamentePreservandoCompras(u);
        return nombre;
    }

    /**
     * Respalda el snapshot histórico de compras, desvincula las órdenes (usuario_id = NULL)
     * y ejecuta el DELETE físico del usuario (carrito y reseñas caen por CASCADE).
     */
    private void eliminarFisicamentePreservandoCompras(Usuario u) {
        usuarios.respaldarSnapshotCompras(u.getId(), u.getNombre(), u.getCorreo());
        usuarios.desvincularCompras(u.getId());
        usuarios.eliminarPorId(u.getId());
    }

    // ------------------------- Auxiliares -------------------------

    /** Usuario de la sesión; si ya no existe, 401 (la sesión dejó de ser válida). */
    private Usuario propio(Long usuarioId) {
        return usuarios.findById(usuarioId)
                .orElseThrow(() -> new NegocioException(HttpStatus.UNAUTHORIZED, SesionActiva.SESION_INVALIDA));
    }

    private Usuario existente(Long id) {
        return usuarios.findById(id)
                .orElseThrow(() -> new NegocioException(HttpStatus.NOT_FOUND, "El usuario solicitado no existe."));
    }

    private void protegerUltimoAdmin(Usuario u) {
        if (u.esAdministrador() && usuarios.countByRol(Rol.ADMINISTRADOR) <= 1) {
            throw new NegocioException(HttpStatus.CONFLICT, ULTIMO_ADMIN);
        }
    }

    private void verificarPasswordActual(Usuario u, String passwordActual) {
        if (passwordActual == null || passwordActual.isBlank()
                || !passwordEncoder.matches(passwordActual, u.getPasswordHash())) {
            throw new NegocioException(HttpStatus.BAD_REQUEST, "La contraseña actual no es correcta.");
        }
    }

    private static String validarNombre(String nombre) {
        String n = nombre == null ? "" : nombre.trim();
        if (n.length() < 2 || n.length() > 100) {
            throw new NegocioException(HttpStatus.BAD_REQUEST, "El nombre debe tener entre 2 y 100 caracteres.");
        }
        return n;
    }

    /**
     * El formato ya lo validó @Pattern; aquí se repite (defensa) y se normaliza a "0414-1234567".
     * @return teléfono normalizado o null si venía vacío
     */
    private static String validarTelefono(String telefono) {
        String t = telefono == null ? "" : telefono.trim();
        if (!t.isEmpty() && !t.matches(UsuarioModel.REGEX_TELEFONO)) {
            throw new NegocioException(HttpStatus.BAD_REQUEST, UsuarioModel.MENSAJE_TELEFONO);
        }
        return UsuarioModel.normalizarTelefono(t);
    }

    private static String normalizarCorreo(String correo) {
        return correo == null ? "" : correo.trim().toLowerCase(Locale.ROOT);
    }
}
