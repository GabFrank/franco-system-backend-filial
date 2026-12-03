package com.franco.dev.service.personas;

import com.franco.dev.domain.personas.Usuario;
import com.franco.dev.repository.personas.UsuarioRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** El buscador acotado de usuarios, como en el central: por id, nickname o nombre; por documento solo con rol. */
@Service
@Transactional(readOnly = true)
public class UsuariosResumenService {

    static final int MINIMO_TEXTO = 2;
    static final int MAXIMO_FILAS = 50;
    static final int MINIMO_DOCUMENTO = 6;
    /** Valor que ningún id ni documento tiene: deja afuera esa condición de la consulta. */
    private static final long SIN_ID = -1L;
    private static final String SIN_DOCUMENTO = "•";

    private final UsuarioRepository usuarios;

    public UsuariosResumenService(UsuarioRepository usuarios) {
        this.usuarios = usuarios;
    }

    public List<Usuario> buscarUsuarios(String texto, boolean porDocumento) {
        String t = limpiar(texto);
        if (t.length() < MINIMO_TEXTO) return Collections.emptyList();
        return usuarios.buscarResumen(id(t), like(t), documento(t, porDocumento), PageRequest.of(0, MAXIMO_FILAS));
    }

    /** Los buscadores del desktop mandan «%» con el campo vacío: es lo mismo que sin texto. */
    static String limpiar(String texto) {
        String t = texto == null ? "" : texto.trim();
        return "%".equals(t) ? "" : t;
    }

    static long id(String t) {
        if (t.length() > 18 || !t.chars().allMatch(Character::isDigit)) return SIN_ID;
        return Long.parseLong(t);
    }

    /** Coincidencia parcial sin comodines del usuario: `%` y `_` valen literal (escape `!`). */
    static String like(String t) {
        String escapado = t.toUpperCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return "%" + escapado + "%";
    }

    static String documento(String t, boolean porDocumento) {
        return porDocumento && t.length() >= MINIMO_DOCUMENTO ? t : SIN_DOCUMENTO;
    }
}
