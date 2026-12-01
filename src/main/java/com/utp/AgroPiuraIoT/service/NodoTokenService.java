package com.utp.AgroPiuraIoT.service;

import com.utp.AgroPiuraIoT.model.entity.DispositivoIoT;
import com.utp.AgroPiuraIoT.repository.DispositivoIoTRepository;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Token con el que un nodo ESP32 se identifica ante la API de telemetría (A1/C3).
 * <p>
 * Formato estructurado {@code ap_<idNodo>_<secreto>} (C3): el prefijo permite búsqueda
 * directa O(1) por clave primaria en {@link com.utp.AgroPiuraIoT.security.TokenNodoService}
 * (evitando escaneo O(N) con BCrypt), mientras el secreto aporta 256 bits de entropía
 * ({@link SecureRandom}, 43 caracteres Base64 URL sin relleno). El token completo se guarda
 * únicamente como hash BCrypt (≤ 72 bytes) y el texto plano se devuelve una sola vez.
 * Nunca se escribe en logs.
 */
@Service
public class NodoTokenService {

    private static final Logger log = LoggerFactory.getLogger(NodoTokenService.class);

    public static final String PREFIJO_TOKEN = "ap_";

    /** 32 bytes = 256 bits de azar; en Base64 URL son 43 caracteres (token total ≤ 72 bytes para BCrypt). */
    private static final int BYTES_SECRETO = 32;
    private static final int MAX_BYTES_BCRYPT = 72;
    private static final Pattern FORMATO_TOKEN = Pattern.compile("^ap_(\\d+)_([A-Za-z0-9_-]{32,64})$");

    private final SecureRandom azar = new SecureRandom();
    private final PasswordEncoder encoder;
    private final DispositivoIoTRepository dispositivos;

    public NodoTokenService(PasswordEncoder encoder, DispositivoIoTRepository dispositivos) {
        this.encoder = encoder;
        this.dispositivos = dispositivos;
    }

    /**
     * Genera un token nuevo con formato {@code ap_<idNodo>_<secreto>}, guarda su hash BCrypt
     * y devuelve el texto plano. Si el nodo ya tenía token, el anterior deja de ser válido.
     */
    @Transactional
    public String asignarToken(DispositivoIoT nodo) {
        if (nodo.getIdDispositivo() == null) {
            nodo = dispositivos.save(nodo);
        }
        String token = PREFIJO_TOKEN + nodo.getIdDispositivo() + "_" + generarToken();
        nodo.setTokenHash(encoder.encode(token));
        dispositivos.save(nodo);
        log.info("Token asignado al nodo {}", nodo.getIdDispositivo());
        return token;
    }

    /**
     * Extrae el identificador del nodo de un token estructurado {@code ap_<idNodo>_<secreto>}.
     * Devuelve vacío si el formato es inválido o supera el límite de 72 bytes de BCrypt.
     */
    public static Optional<Integer> extraerIdNodo(String token) {
        if (token == null || token.isBlank() || token.length() > MAX_BYTES_BCRYPT) {
            return Optional.empty();
        }
        Matcher matcher = FORMATO_TOKEN.matcher(token);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        try {
            int id = Integer.parseInt(matcher.group(1));
            return id > 0 ? Optional.of(id) : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /**
     * Comprueba que el token pertenezca al nodo indicado en O(1). Devuelve {@code false}
     * (sin dar más detalle) si el nodo no existe, no tiene token o el token no
     * coincide, para no revelar qué nodos existen.
     */
    @Transactional(readOnly = true)
    public boolean verificar(Integer idNodo, String token) {
        if (idNodo == null || token == null || token.isBlank()) {
            return false;
        }
        String limpio = token.trim();
        Optional<Integer> idEnToken = extraerIdNodo(limpio);
        if (idEnToken.isPresent() && !idEnToken.get().equals(idNodo)) {
            log.warn("Token rechazado para el nodo {}", idNodo);
            return false;
        }
        boolean valido = dispositivos.findById(idNodo)
                .filter(DispositivoIoT::tieneToken)
                .map(nodo -> encoder.matches(limpio, nodo.getTokenHash()))
                .orElse(false);
        if (!valido) {
            log.warn("Token rechazado para el nodo {}", idNodo);
        }
        return valido;
    }

    String generarToken() {
        byte[] bytes = new byte[BYTES_SECRETO];
        azar.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
