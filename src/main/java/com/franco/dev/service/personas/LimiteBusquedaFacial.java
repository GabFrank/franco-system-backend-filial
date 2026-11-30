package com.franco.dev.service.personas;

import graphql.GraphQLException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tope de búsquedas por rostro por sesión en una ventana de tiempo, igual que en el central. Cada consulta se cuenta
 * al empezar (así una ráfaga en paralelo no pasa entera). En memoria: un proceso por filial.
 */
@Component
public class LimiteBusquedaFacial {

    static final int MAX_BUSQUEDAS = 300;
    static final long VENTANA_MS = 10 * 60 * 1000L;
    /** Por encima de esta cantidad de sesiones se purgan las vencidas. */
    static final int MAX_CLAVES = 5000;
    static final String MENSAJE = "Demasiados intentos de verificación facial. Espere unos minutos e intente de nuevo.";

    private final Map<String, Deque<Long>> consultas = new ConcurrentHashMap<>();
    private Clock clock = Clock.systemUTC();

    /** Cuenta la consulta, o lanza si la sesión agotó las suyas. */
    public void exigirDisponible() {
        long ahora = clock.millis();
        if (consultas.size() > MAX_CLAVES) purgar(ahora);
        String clave = sesion();
        while (true) {
            Deque<Long> d = consultas.computeIfAbsent(clave, k -> new ArrayDeque<>());
            synchronized (d) {
                // La purga pudo sacarla del mapa entre el computeIfAbsent y el lock: se vuelve a tomar.
                if (consultas.get(clave) != d) continue;
                vencer(d, ahora);
                if (d.size() >= MAX_BUSQUEDAS) throw new GraphQLException(MENSAJE);
                d.addLast(ahora);
                return;
            }
        }
    }

    private void purgar(long ahora) {
        consultas.entrySet().removeIf(e -> {
            synchronized (e.getValue()) {
                vencer(e.getValue(), ahora);
                return e.getValue().isEmpty();
            }
        });
    }

    private static void vencer(Deque<Long> d, long ahora) {
        while (!d.isEmpty() && ahora - d.peekFirst() >= VENTANA_MS) d.pollFirst();
    }

    private static String sesion() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getName() != null ? auth.getName().trim().toUpperCase() : "";
    }

    void setClock(Clock clock) {
        this.clock = clock;
    }
}
