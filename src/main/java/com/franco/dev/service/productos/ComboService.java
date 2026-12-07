package com.franco.dev.service.productos;

import com.franco.dev.domain.productos.Combo;
import com.franco.dev.repository.productos.ComboRepository;
import com.franco.dev.service.CrudService;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/** Los combos los administra el central; aca solo se leen (llegan por replicacion). */
@Service
public class ComboService extends CrudService<Combo, ComboRepository> {

    private final ComboRepository repository;
    private final Environment env;

    public ComboService(ComboRepository repository, Environment env) {
        this.repository = repository;
        this.env = env;
    }

    @Override
    public ComboRepository getRepository() {
        return repository;
    }

    /** Combo activo de ese codigo que vale en esta sucursal, o null. El cajero puede tipear en minusculas. */
    public Combo porCodigo(String texto) {
        if (texto == null || texto.trim().isEmpty()) return null;
        return repository.findDisponible(texto.trim().toUpperCase(), sucursalIdPropia());
    }

    private Long sucursalIdPropia() {
        String valor = env.getProperty("sucursalId");
        if (valor == null) return -1L;
        try {
            return Long.valueOf(valor.trim());
        } catch (NumberFormatException e) {
            return -1L;
        }
    }
}
