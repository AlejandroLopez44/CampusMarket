/**
 * =====================================================================
 * ApiClient — Clase base de la capa CONTROL del frontend.
 * ---------------------------------------------------------------------
 * Transversal a todas las Historias de Usuario (Sprint 1 + Sprint 2).
 *
 * Responsabilidad única (SRP): encapsular la comunicación HTTP con el
 * backend (fetch, cookie de sesión, timeout, descarga binaria y traducción
 * uniforme de errores y sesiones expiradas).
 *
 * POO / SOLID:
 *  • Herencia + OCP: cada *ClientController extiende esta clase y agrega
 *    sus operaciones sin modificarla.
 *  • DIP: las vistas nunca llaman a fetch(); dependen de los controladores.
 * =====================================================================
 */

/** Sobre "mensaje + datos" que devuelve el backend (RespuestaApi<T>). */
export interface RespuestaApi<T> {
  mensaje: string
  datos: T
}

/** Opciones extendidas para controlar si un 401 dispara el aviso global de sesión expirada. */
export interface OpcionesPeticion extends RequestInit {
  omitirAvisoSesion?: boolean
}

/**
 * Error de API con información útil para la vista.
 * @property status   código HTTP (0 = sin conexión / timeout)
 * @property errores  errores por campo (validación de formularios)
 * @property extra    cuerpo completo (p. ej. stockActual)
 */
export class ApiError extends Error {
  constructor(
    public readonly status: number,
    mensaje: string,
    public readonly errores: Record<string, string> = {},
    public readonly extra: Record<string, unknown> = {},
  ) {
    super(mensaje)
    this.name = 'ApiError'
  }
}

export abstract class ApiClient {
  /** Tiempo máximo de espera. El RNF pide < 2 s; 10 s evita colgar la UI si el servidor cae. */
  private static readonly TIMEOUT_MS = 10_000

  /**
   * Callback global registrado por App.vue para reaccionar cuando una sesión
   * activa expira en el servidor o la cuenta fue eliminada (HTTP 401).
   */
  static alExpirarSesion: (() => void) | null = null

  /** @param baseUrl prefijo del recurso REST, p. ej. "/api/productos" */
  protected constructor(private readonly baseUrl: string) {}

  /**
   * Ejecuta una petición HTTP y devuelve el JSON tipado.
   * @param ruta     sufijo de la URL ("" para la raíz del recurso)
   * @param opciones método, cuerpo, omitirAvisoSesion, etc.
   * @returns cuerpo de la respuesta como T
   * @throws ApiError con el mensaje del backend o uno de conexión
   */
  protected async request<T>(ruta: string, opciones: OpcionesPeticion = {}): Promise<T> {
    const { omitirAvisoSesion = false, ...fetchOpciones } = opciones
    const urlCompleta = this.baseUrl + ruta
    const abortador = new AbortController()
    const temporizador = setTimeout(() => abortador.abort(), ApiClient.TIMEOUT_MS)
    try {
      const resp = await fetch(urlCompleta, {
        ...fetchOpciones,
        credentials: 'include', // Envía la cookie JSESSIONID (sesión activa)
        headers: { 'Content-Type': 'application/json', ...(fetchOpciones.headers ?? {}) },
        signal: abortador.signal,
      })
      if (resp.status === 204) return undefined as T

      const cuerpo = await resp.json().catch(() => ({}))
      if (!resp.ok) {
        if (resp.status === 401 && !omitirAvisoSesion && urlCompleta !== '/api/usuarios/login') {
          ApiClient.alExpirarSesion?.()
        }
        // El backend siempre responde { status, mensaje, errores? }: un único formato que interpretar.
        throw new ApiError(resp.status, cuerpo.mensaje ?? 'Ocurrió un error inesperado.', cuerpo.errores ?? {}, cuerpo)
      }
      return cuerpo as T
    } catch (e) {
      if (e instanceof ApiError) throw e
      // fetch solo falla así por red caída, servidor apagado o timeout.
      throw new ApiError(0, 'No se pudo conectar con el servidor. Intente nuevamente.')
    } finally {
      clearTimeout(temporizador)
    }
  }

  /**
   * Descarga un recurso binario (p. ej. PDF de Biblioteca Virtual) respetando
   * la cookie de sesión, el timeout y el formato de errores del backend.
   */
  protected async descargarBlob(ruta: string): Promise<{ blob: Blob; nombreArchivo: string | null }> {
    const urlCompleta = this.baseUrl + ruta
    const abortador = new AbortController()
    const temporizador = setTimeout(() => abortador.abort(), ApiClient.TIMEOUT_MS)
    try {
      const resp = await fetch(urlCompleta, {
        method: 'GET',
        credentials: 'include',
        signal: abortador.signal,
      })
      if (!resp.ok) {
        const cuerpo = await resp.json().catch(() => ({}))
        if (resp.status === 401) {
          ApiClient.alExpirarSesion?.()
        }
        throw new ApiError(resp.status, cuerpo.mensaje ?? 'No se pudo descargar el archivo.', cuerpo.errores ?? {}, cuerpo)
      }
      const disposicion = resp.headers.get('Content-Disposition')
      const nombreArchivo = extraerNombreArchivo(disposicion)
      const blob = await resp.blob()
      return { blob, nombreArchivo }
    } catch (e) {
      if (e instanceof ApiError) throw e
      throw new ApiError(0, 'No se pudo conectar con el servidor para descargar el archivo.')
    } finally {
      clearTimeout(temporizador)
    }
  }

  /** Atajo GET. */
  protected get<T>(ruta = '', omitirAvisoSesion = false): Promise<T> {
    return this.request<T>(ruta, { omitirAvisoSesion })
  }

  /** Atajo POST con cuerpo JSON opcional. */
  protected post<T>(ruta = '', cuerpo?: unknown): Promise<T> {
    return this.request<T>(ruta, { method: 'POST', body: cuerpo === undefined ? undefined : JSON.stringify(cuerpo) })
  }

  /** Atajo PUT con cuerpo JSON opcional (Sprint 2: actualizaciones). */
  protected put<T>(ruta = '', cuerpo?: unknown): Promise<T> {
    return this.request<T>(ruta, { method: 'PUT', body: cuerpo === undefined ? undefined : JSON.stringify(cuerpo) })
  }

  /** Atajo DELETE con cuerpo JSON opcional (p. ej. confirmar contraseña al eliminar perfil). */
  protected delete<T>(ruta = '', cuerpo?: unknown): Promise<T> {
    return this.request<T>(ruta, { method: 'DELETE', body: cuerpo === undefined ? undefined : JSON.stringify(cuerpo) })
  }
}

/** Extrae el nombre de archivo de una cabecera Content-Disposition si viene presente. */
function extraerNombreArchivo(disposicion: string | null): string | null {
  if (!disposicion) return null
  const utf8 = /filename\*=UTF-8''([^;\s]+)/i.exec(disposicion)
  if (utf8?.[1]) {
    try {
      return decodeURIComponent(utf8[1])
    } catch {
      return utf8[1]
    }
  }
  const simple = /filename="?([^";]+)"?/i.exec(disposicion)
  return simple?.[1]?.trim() ?? null
}

/**
 * Formatea un monto en Bolívares (única moneda del sistema).
 * @example formatearBs(1500) → "Bs. 1.500,00"
 */
export function formatearBs(monto: number): string {
  return 'Bs. ' + Number(monto).toLocaleString('es-VE', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

/** Formatea una fecha ISO del backend en formato local venezolano. */
export function formatearFecha(iso: string): string {
  return new Date(iso).toLocaleDateString('es-VE', { day: '2-digit', month: 'short', year: 'numeric' })
}
