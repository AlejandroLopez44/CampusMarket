/**
 * =====================================================================
 * UsuarioClientController — Capa CONTROL (cliente) del módulo Usuario.
 * ---------------------------------------------------------------------
 * Sprint 1: HU-07 Registro de Cuenta · HU-02 Consultar Perfil (+ login/logout).
 * Sprint 2: Modificar y Eliminar Perfil propio + Moderación de usuarios (Admin).
 *
 * Responsabilidad única (SRP): llamadas REST de usuario, validación previa
 * de formularios y el ESTADO DE SESIÓN compartido por toda la interfaz.
 *
 * SOLID: hereda de ApiClient (OCP); las vistas dependen de esta clase y no
 * de fetch (DIP). Se exporta UNA instancia (Singleton) para que todas las
 * vistas compartan la misma sesión.
 * =====================================================================
 */
import { reactive } from 'vue'
import { ApiClient, ApiError, type RespuestaApi } from './ApiClient'

export type Rol = 'ESTUDIANTE' | 'ADMINISTRADOR'

/** Perfil del usuario autenticado (HU-02). */
export interface Perfil {
  id: number
  nombre: string
  correo: string
  rol: Rol
  telefono: string | null
}

/** Datos del formulario de registro (HU-07). */
export interface RegistroDatos {
  nombre: string
  correo: string
  telefono: string
  password: string
  confirmarPassword: string
}

/** Sprint 2 — Datos para actualizar el perfil propio. */
export interface ActualizarPerfilDatos {
  nombre: string
  telefono: string
  passwordActual?: string
  passwordNueva?: string
}

/** Sprint 2 — Usuario listado en el panel de moderación del administrador. */
export interface UsuarioAdmin {
  id: number
  nombre: string
  correo: string
  rol: Rol
  telefono: string | null
  fechaRegistro: string
}

/** Sprint 2 — Datos editables de un usuario por el administrador. */
export interface AdminActualizarUsuarioDatos {
  nombre: string
  telefono: string
  rol: Rol
}

class UsuarioClientController extends ApiClient {
  /** Mismo patrón que el backend: validación estricta del dominio UCAB. */
  static readonly REGEX_CORREO_UCAB = /^[a-z0-9._%+-]+@est\.ucab\.edu\.ve$/

  /** Igual que UsuarioModel.REGEX_TELEFONO del backend: código permitido + 7 dígitos, guion opcional. */
  static readonly REGEX_TELEFONO = /^0(412|414|416|424|426|212)-?[0-9]{7}$/

  /** Máximo de caracteres del campo teléfono ("0414-1234567"). */
  static readonly MAX_TELEFONO = 12

  /** Estado reactivo: cualquier vista que lo lea se actualiza sola al cambiar. */
  readonly estado = reactive<{ usuario: Perfil | null }>({ usuario: null })

  constructor() {
    super('/api/usuarios')
  }

  /** @returns true si hay una sesión activa. */
  get autenticado(): boolean {
    return this.estado.usuario !== null
  }

  /** @returns true si el usuario autenticado es administrador. */
  get esAdmin(): boolean {
    return this.estado.usuario?.rol === 'ADMINISTRADOR'
  }

  /** @returns true si el usuario autenticado es estudiante (único rol que compra y reseña). */
  get esEstudiante(): boolean {
    return this.estado.usuario?.rol === 'ESTUDIANTE'
  }

  /** Máximo de caracteres del teléfono, expuesto para las vistas. */
  get maxTelefono(): number {
    return UsuarioClientController.MAX_TELEFONO
  }

  /** Limpia el estado de sesión en memoria (p. ej. al expirar cookie o eliminar cuenta). */
  limpiarSesionLocal(): void {
    this.estado.usuario = null
  }

  /**
   * Validación en el cliente del registro (UX inmediata).
   * @returns mapa campo → mensaje; vacío si todo es válido
   */
  validarRegistro(d: RegistroDatos): Record<string, string> {
    const errores: Record<string, string> = {}
    if (!d.nombre.trim()) errores.nombre = 'El nombre es obligatorio'
    if (!UsuarioClientController.REGEX_CORREO_UCAB.test(d.correo.trim().toLowerCase())) {
      errores.correo = 'Use su correo institucional @est.ucab.edu.ve'
    }
    if (d.telefono.trim() && !UsuarioClientController.REGEX_TELEFONO.test(d.telefono.trim())) {
      errores.telefono = 'Use un código 0412, 0414, 0416, 0424, 0426 o 0212 y 7 dígitos (ej. 0414-1234567)'
    }
    if (d.password.length < 8) errores.password = 'La contraseña debe tener al menos 8 caracteres'
    if (d.password !== d.confirmarPassword) errores.confirmarPassword = 'Las contraseñas no coinciden'
    return errores
  }

  /** Sprint 2 — Validación previa del formulario "Editar perfil". */
  validarActualizacionPerfil(d: ActualizarPerfilDatos): Record<string, string> {
    const errores: Record<string, string> = {}
    const nombre = d.nombre.trim()
    if (nombre.length < 2 || nombre.length > 100) {
      errores.nombre = 'El nombre debe tener entre 2 y 100 caracteres'
    }
    if (d.telefono.trim() && !UsuarioClientController.REGEX_TELEFONO.test(d.telefono.trim())) {
      errores.telefono = 'Use un código 0412, 0414, 0416, 0424, 0426 o 0212 y 7 dígitos (ej. 0414-1234567)'
    }
    const nueva = d.passwordNueva ?? ''
    if (nueva.trim().length > 0 || nueva.length > 0) {
      if (!(d.passwordActual ?? '').trim()) {
        errores.passwordActual = 'Ingrese su contraseña actual para confirmar el cambio'
      }
      if (nueva.length < 8 || nueva.length > 64) {
        errores.passwordNueva = 'La contraseña nueva debe tener entre 8 y 64 caracteres'
      }
    }
    return errores
  }

  /** Sprint 2 — Validación previa para edición de usuario por el administrador. */
  validarActualizacionAdmin(d: AdminActualizarUsuarioDatos): Record<string, string> {
    const errores: Record<string, string> = {}
    const nombre = d.nombre.trim()
    if (nombre.length < 2 || nombre.length > 100) {
      errores.nombre = 'El nombre debe tener entre 2 y 100 caracteres'
    }
    if (d.telefono.trim() && !UsuarioClientController.REGEX_TELEFONO.test(d.telefono.trim())) {
      errores.telefono = 'Use un código 0412, 0414, 0416, 0424, 0426 o 0212 y 7 dígitos (ej. 0414-1234567)'
    }
    return errores
  }

  /** POST /registro (HU-07). */
  registrar(d: RegistroDatos): Promise<RespuestaApi<Perfil>> {
    return this.post('/registro', {
      nombre: d.nombre.trim(),
      correo: d.correo.trim().toLowerCase(),
      telefono: d.telefono.trim(),
      password: d.password,
    })
  }

  /** POST /login: guarda el perfil en el estado compartido. */
  async iniciarSesion(correo: string, password: string): Promise<Perfil> {
    const perfil = await this.post<Perfil>('/login', { correo: correo.trim().toLowerCase(), password })
    this.estado.usuario = perfil
    return perfil
  }

  /** POST /logout y limpieza del estado local. */
  async cerrarSesion(): Promise<void> {
    try {
      await this.post('/logout')
    } finally {
      this.limpiarSesionLocal()
    }
  }

  /**
   * GET /perfil (HU-02). Lectura directa desde la BD.
   * @param silencioso si es true, un 401 no dispara el diálogo global de sesión expirada
   */
  async consultarPerfil(silencioso = false): Promise<Perfil> {
    const perfil = await this.get<Perfil>('/perfil', silencioso)
    this.estado.usuario = perfil
    return perfil
  }

  /** Al recargar la página, recupera la sesión si la cookie sigue vigente. */
  async restaurarSesion(): Promise<void> {
    try {
      await this.consultarPerfil(true)
    } catch (e) {
      if (!(e instanceof ApiError) || e.status !== 401) console.warn('No se pudo restaurar la sesión', e)
      this.limpiarSesionLocal()
    }
  }

  /** PUT /api/usuarios/perfil — Sprint 2: actualiza nombre, teléfono y opcionalmente clave. */
  async actualizarPerfil(d: ActualizarPerfilDatos): Promise<RespuestaApi<Perfil>> {
    const r = await this.put<RespuestaApi<Perfil>>('/perfil', {
      nombre: d.nombre.trim(),
      telefono: d.telefono.trim(),
      passwordActual: d.passwordActual ?? '',
      passwordNueva: d.passwordNueva ?? '',
    })
    this.estado.usuario = r.datos
    return r
  }

  /** DELETE /api/usuarios/perfil — Sprint 2: elimina físicamente la cuenta propia. */
  async eliminarPerfil(passwordActual: string): Promise<RespuestaApi<null>> {
    const r = await this.delete<RespuestaApi<null>>('/perfil', { passwordActual })
    this.limpiarSesionLocal()
    return r
  }

  // ------------------------- Moderación (solo ADMINISTRADOR) -------------------------

  /** GET /api/usuarios — lista todos los usuarios registrados. */
  listarUsuarios(): Promise<UsuarioAdmin[]> {
    return this.get<UsuarioAdmin[]>('')
  }

  /** PUT /api/usuarios/{id} — edita nombre, teléfono y rol de un usuario. */
  async actualizarUsuarioAdmin(id: number, d: AdminActualizarUsuarioDatos): Promise<RespuestaApi<UsuarioAdmin>> {
    const r = await this.put<RespuestaApi<UsuarioAdmin>>(`/${id}`, {
      nombre: d.nombre.trim(),
      telefono: d.telefono.trim(),
      rol: d.rol,
    })
    if (this.estado.usuario?.id === id) {
      this.estado.usuario = {
        id: r.datos.id,
        nombre: r.datos.nombre,
        correo: r.datos.correo,
        rol: r.datos.rol,
        telefono: r.datos.telefono,
      }
    }
    return r
  }

  /** DELETE /api/usuarios/{id} — elimina físicamente a otro usuario. */
  eliminarUsuarioAdmin(id: number): Promise<RespuestaApi<null>> {
    return this.delete<RespuestaApi<null>>(`/${id}`)
  }
}

/** Instancia única compartida (Singleton). */
export const usuarioController = new UsuarioClientController()
