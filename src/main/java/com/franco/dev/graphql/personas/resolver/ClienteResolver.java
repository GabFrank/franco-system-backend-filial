package com.franco.dev.graphql.personas.resolver;

import com.franco.dev.domain.general.Contacto;
import com.franco.dev.domain.personas.Cliente;
import com.franco.dev.domain.personas.Usuario;
import com.franco.dev.service.general.ContactoService;
import com.franco.dev.service.personas.PersonaService;
import com.franco.dev.service.personas.UsuarioService;
import graphql.kickstart.tools.GraphQLResolver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
public class ClienteResolver implements GraphQLResolver<Cliente> {

    @Autowired
    private PersonaService personaService;

    @Autowired
    private UsuarioService usuarioService;

    @Autowired
    private ContactoService contactoService;

    @Autowired
    private com.franco.dev.service.financiero.TopeDescuentoFacturaValidator topeDescuentoValidator;

    @Autowired
    private com.franco.dev.service.personas.GrupoConvenioFuente grupoConvenioFuente;

    /** Tope de descuento que no es el global: el propio o el del grupo de convenio principal (#735). */
    public Double descuentoTopeEfectivo(Cliente e) {
        java.math.BigDecimal pct = topeDescuentoValidator.topePropio(e.getId());
        return pct != null ? pct.doubleValue() : null;
    }

    /** Grupo de convenio principal activo del cliente, o null (#735). */
    public com.franco.dev.domain.personas.GrupoConvenio grupoPrincipal(Cliente e) {
        return grupoConvenioFuente.principalActivo(e.getId()).orElse(null);
    }

    public List<Contacto> contactos(Cliente e) {
        return contactoService.findByPersonaId(e.getPersona().getId());
    }

    public String nombre(Cliente e) {
        return e.getPersona().getNombre();
    }
    public Double saldo(Cliente e) {
        return 0.0;
    }

    public String documento(Cliente e) {
        return e.getPersona().getDocumento();
    }

    public Optional<Usuario> usuarioId(Cliente e) {
        return usuarioService.findById(e.getUsuario().getId());
    }

}
