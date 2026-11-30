package com.franco.dev.graphql.personas;

import com.franco.dev.domain.personas.Persona;
import com.franco.dev.graphql.personas.input.PersonaInput;
import com.franco.dev.service.personas.PersonaService;
import com.franco.dev.service.personas.UsuarioService;
import graphql.kickstart.tools.GraphQLMutationResolver;
import graphql.kickstart.tools.GraphQLQueryResolver;
import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
public class PersonaGraphQL implements GraphQLQueryResolver, GraphQLMutationResolver {

    /** Lecturas de personas y usuarios: los mismos roles que en el central (personas, usuarios, RRHH y compras). */
    public static final String[] ROLES_LECTURA_PERSONAS = {
            "VER PERSONAS", "EDITAR PERSONAS", "VER USUARIOS", "EDITAR USUARIOS",
            "VER FUNCIONARIOS", "CREAR FUNCIONARIOS", "EDITAR FUNCIONARIOS", "RRHH VER", "RRHH GESTIONAR",
            "ANALISIS DE CAJA", "ANALISIS FINANCIERO", "ANALISIS CONTABLE", "VER PRECIO COSTO",
            "RECIBIR PEDIDOS", "TESORERIA VER", "TESORERIA GESTIONAR"};

    /** Buscar persona por texto: además, la caja (cliente para la factura) y facturación. */
    static final String[] ROLES_BUSCAR_PERSONA = java.util.stream.Stream.concat(
            java.util.Arrays.stream(ROLES_LECTURA_PERSONAS),
            java.util.stream.Stream.of("VENTA TOUCH", "FACTURACION VER", "FACTURACION EMITIR")).toArray(String[]::new);

    @Autowired
    private PersonaService service;

    @Autowired
    private UsuarioService usuarioService;

    @Autowired
    private com.franco.dev.service.seguridad.RolSesionService rolSesionService;

    @Autowired
    private com.franco.dev.service.seguridad.UsuarioSesionService usuarioSesionService;

    /**
     * Control de rol en las lecturas de personas y usuarios (`personas.lecturas.restringidas`, apagado por defecto,
     * en el application.properties del directorio del filial). Se lee al arrancar.
     */
    @Value("${personas.lecturas.restringidas:false}")
    private boolean lecturasRestringidas;

    public Optional<Persona> persona(Long id) {
        if (lecturasRestringidas && !esPersonaPropia(id)) rolSesionService.exigirRol(ROLES_LECTURA_PERSONAS);
        return service.findById(id);
    }

    public List<Persona> personaSearch(String texto) {
        if (lecturasRestringidas) rolSesionService.exigirRol(ROLES_BUSCAR_PERSONA);
        return service.findByAll(texto);
    }

    /** `personaId` es la persona del usuario de la sesión. */
    boolean esPersonaPropia(Long personaId) {
        if (personaId == null) return false;
        return usuarioSesionService.idDelUsuarioAutenticado()
                .flatMap(usuarioService::findById)
                .map(u -> u.getPersona() != null && personaId.equals(u.getPersona().getId()))
                .orElse(false);
    }

    public List<Persona> personas(int page, int size){
        if (lecturasRestringidas) rolSesionService.exigirRol(ROLES_LECTURA_PERSONAS);
        Pageable pageable = PageRequest.of(page,size);
        return service.getRepository().findAll(pageable).getContent();
    }

    public Page<Persona> personasPage(int page, int size) {
        if (lecturasRestringidas) rolSesionService.exigirRol(ROLES_LECTURA_PERSONAS);
        Pageable pageable = PageRequest.of(page, size);
        return service.getRepository().findAll(pageable);
    }

    public Page<Persona> personaSearchPage(String texto, int page, int size) {
        if (lecturasRestringidas) rolSesionService.exigirRol(ROLES_LECTURA_PERSONAS);
        Pageable pageable = PageRequest.of(page, size);
        return service.findByAll(texto, pageable);
    }

    public Persona personaPorDocumento(String texto) {
        return service.findByDocumento(texto);
    }

    public Persona savePersona(PersonaInput input){
        ModelMapper m = new ModelMapper();
        Persona e = m.map(input, Persona.class);
        if(input.getUsuarioId()!=null) e.setUsuario(usuarioService.findById(input.getUsuarioId()).orElse(null));
        return service.save(e);
    }

    public Persona updatePersona(Long id, PersonaInput personaInput){
        ModelMapper m = new ModelMapper();
        Persona persona = service.getOne(id);
        persona = m.map(personaInput, Persona.class);
        return service.save(persona);
    }

    public Boolean deletePersona(Long id){
        return service.deleteById(id);
    }

    public Long countPersona(){
        return service.count();
    }
}
