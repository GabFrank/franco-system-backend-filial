package com.franco.dev.graphql.financiero;

import com.franco.dev.domain.empresarial.PuntoDeVenta;
import com.franco.dev.domain.empresarial.Sucursal;
import com.franco.dev.domain.financiero.*;
import com.franco.dev.domain.operaciones.Cobro;
import com.franco.dev.domain.operaciones.CobroDetalle;
import com.franco.dev.domain.operaciones.Delivery;
import com.franco.dev.domain.operaciones.Venta;
import com.franco.dev.domain.operaciones.VentaItem;
import com.franco.dev.domain.productos.Producto;
import com.franco.dev.domain.personas.Cliente;
import com.franco.dev.service.general.PaisService;
import com.franco.dev.domain.personas.Persona;
import com.franco.dev.domain.personas.Usuario;
import com.franco.dev.graphql.financiero.input.FacturaLegalInput;
import com.franco.dev.graphql.financiero.input.FacturaLegalItemInput;
import com.franco.dev.graphql.operaciones.input.CobroDetalleInput;
import com.franco.dev.service.empresarial.PuntoDeVentaService;
import com.franco.dev.service.empresarial.SucursalService;
import com.franco.dev.service.financiero.*;
import com.franco.dev.service.impresion.ImpresionService;
import com.franco.dev.service.impresion.PagosTicketAgrupador;
import com.franco.dev.service.operaciones.CobroDetalleService;
import com.franco.dev.service.operaciones.LoteTicketService;
import com.franco.dev.service.operaciones.PrecioCobrado;
import com.franco.dev.service.operaciones.VentaService;
import com.franco.dev.service.personas.ClienteService;
import com.franco.dev.service.personas.PersonaService;
import com.franco.dev.service.personas.UsuarioService;
import com.franco.dev.service.productos.ProductoService;
import com.franco.dev.service.utils.ImageService;
import com.franco.dev.service.sifen.service.SifenService;
import com.franco.dev.utilitarios.NumeroALetrasService;
import com.franco.dev.utilitarios.print.QRCodeImageGenerator;
import com.franco.dev.utilitarios.print.TicketFormato;
import com.franco.dev.utilitarios.print.escpos.EscPos;
import com.franco.dev.utilitarios.print.escpos.EscPosConst;
import com.franco.dev.utilitarios.print.escpos.Style;
import com.franco.dev.utilitarios.print.escpos.image.*;
import com.franco.dev.utilitarios.print.output.PrinterOutputStream;
import com.franco.dev.service.seguridad.AuditorUsuarioId;
import graphql.GraphQLException;
import graphql.kickstart.tools.GraphQLMutationResolver;
import graphql.kickstart.tools.GraphQLQueryResolver;
import net.sf.jasperreports.engine.*;
import net.sf.jasperreports.engine.data.JRBeanCollectionDataSource;
import net.sf.jasperreports.engine.export.JRPrintServiceExporter;
import net.sf.jasperreports.export.SimpleExporterInput;
import net.sf.jasperreports.export.SimplePrintServiceExporterConfiguration;
import org.modelmapper.ModelMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.util.ResourceUtils;

import javax.imageio.ImageIO;
import javax.print.PrintService;
import javax.print.PrintServiceLookup;
import javax.print.attribute.HashPrintRequestAttributeSet;
import javax.print.attribute.PrintRequestAttributeSet;
import javax.print.attribute.standard.MediaSizeName;
import javax.print.attribute.standard.OrientationRequested;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.franco.dev.service.impresion.ImpresionService.shortDateTime;
import static com.franco.dev.service.utils.PrintingService.resize;
import static com.franco.dev.utilitarios.CalcularVerificadorRuc.getDigitoVerificadorString;
import static com.franco.dev.utilitarios.DateUtils.dateToStringShort;
import static com.franco.dev.utilitarios.DateUtils.stringToDate;

@Component
public class FacturaLegalGraphQL implements GraphQLQueryResolver, GraphQLMutationResolver {

    @Autowired
    private AuditorUsuarioId auditorUsuarioId;

    private static final Logger log = LoggerFactory.getLogger(FacturaLegalGraphQL.class);

    @Autowired
    private SifenService sifenService;

    @Autowired
    private TopeDescuentoFacturaValidator topeDescuentoValidator;

    @Autowired
    private FacturaLegalService service;

    @Autowired
    private UsuarioService usuarioService;

    @Autowired
    private ClienteService clienteService;

    @Autowired
    private VentaService ventaService;

    /** Resuelve las lineas de lote que van debajo de cada item. */
    @Autowired
    private LoteTicketService loteTicketService;

    @Autowired
    private FacturaLegalItemGraphQL facturaLegalItemGraphQL;


    @Autowired
    private ImageService imageService;

    @Autowired
    private NumeroALetrasService numeroALetrasService;

    @Autowired
    private SucursalService sucursalService;

    @Autowired
    private PersonaService personaService;

    @Autowired
    private PaisService paisService;

    @Autowired
    private PuntoDeVentaService puntoDeVentaService;

    @Autowired
    private TimbradoDetalleService timbradoDetalleService;

    @Autowired
    private ImpresionService impresionService;

    @Autowired
    private FacturaService facturaService;

    @Autowired
    private FacturaLegalItemService facturaLegalItemService;

    @Autowired
    private PdvCajaService pdvCajaService;

    @Autowired
    private CambioService cambioService;

    @Autowired
    private DocumentoElectronicoService documentoElectronicoService;

    @Autowired
    private CobroDetalleService cobroDetalleService;

    @Autowired
    private MonedaService monedaService;

    @Autowired
    private ProductoService productoService;

    @Autowired
    private com.franco.dev.service.financiero.builder.FacturaLegalBuilder facturaLegalBuilder;

    @Autowired
    private com.franco.dev.service.financiero.FacturaSimilarService facturaSimilarService;

    public Optional<FacturaLegal> facturaLegal(Long id, Long sucId) {
        return service.findById(id);
    }

    /**
     * Busca una factura del turno de caja actual que se parezca a la que el cajero está
     * por emitir (mismo cliente, mismo total y mismos items), para poder avisarle antes
     * de emitir un duplicado. Devuelve null si no hay ninguna.
     */
    public com.franco.dev.domain.financiero.dto.FacturaSimilarDto facturaSimilarReciente(
            Long usuarioId, Long clienteId, Double totalFinal,
            List<FacturaLegalItemInput> items, Long sucursalId) {
        return facturaSimilarService.buscarFacturaSimilarReciente(
                usuarioId, clienteId, totalFinal, items, sucursalId);
    }

    public List<FacturaLegal> facturaLegales(int page, int size, Long sucId) {
        Pageable pageable = PageRequest.of(page, size);
        return service.findAll(pageable);
    }

    /** Misma regla que FacturaLegalBuilder: con SIFEN habilitado la factura es electronica (#134). */
    public Boolean facturaElectronicaHabilitada() {
        return sifenService != null && sifenService.isSifenEnabled();
    }

    public Boolean deleteFacturaLegal(Long id, Long sucId) {
        return service.deleteById(id);
    }

    public Long countFacturaLegal() {
        return service.count();
    }

    /**
     * Guarda una factura legal con sus items y opcionalmente la imprime.
     * Este método mantiene compatibilidad con el schema GraphQL existente.
     *
     * @param entity      La factura legal a guardar
     * @param detalleList Lista de items de la factura legal
     * @param printerName Nombre de la impresora (opcional)
     * @param pdvId       ID del punto de venta (requerido)
     * @param print       Si debe imprimir la factura (opcional)
     * @return El timbrado detalle asociado
     */
    public TimbradoDetalle saveFacturaLegal(FacturaLegalInput entity, List<FacturaLegalItemInput> detalleList,
            String printerName, Integer pdvId, Boolean print) {
        // Siempre es alta: el id del input no se usa.
        String op = "FacturaLegalGraphQL.saveFacturaLegal";
        entity.setUsuarioId(auditorUsuarioId.firmante(op, entity.getUsuarioId(), entity.getCajaId()));
        if (detalleList != null) {
            for (FacturaLegalItemInput item : detalleList) {
                if (item != null)
                    item.setUsuarioId(auditorUsuarioId.firmanteSecundario(op, item.getUsuarioId(), entity.getCajaId()));
            }
        }
        try {
            if(print == null){
                print = true;
            }
            // Validar que pdvId no sea null (es requerido según el schema)
            if (pdvId == null) {
                throw new GraphQLException("pdvId es requerido");
            }

            // Tope de descuento del cliente (o el global): se corta antes de tocar nada. La GraphQLException sale
            // con su mensaje por el catch de abajo.
            topeDescuentoValidator.validar(entity.getClienteId(), entity.getDescuentoCobro(),
                    entity.getTotalFinal(), entity.getDescuento());

            // Una sola factura vigente por venta (#221): se corta antes de crear persona o cliente. Sin lock (este
            // metodo no es transaccional); ante una carrera vale el control del builder.
            Venta ventaDeLaFactura = entity.getVentaId() != null
                    ? ventaService.findById(entity.getVentaId()).orElse(null) : null;
            if (ventaDeLaFactura != null) {
                service.exigirSinFacturaVigente(ventaDeLaFactura.getId(), ventaDeLaFactura.getSucursalId());
            }

            // Crear la factura legal
            FacturaLegal facturaLegal = new FacturaLegal();

            // Mapear campos básicos
            facturaLegal.setViaTributaria(entity.getViaTributaria() != null ? entity.getViaTributaria() : false);
            facturaLegal.setCredito(entity.getCredito() != null ? entity.getCredito() : false);
            facturaLegal.setNombre(entity.getNombre());
            facturaLegal.setRuc(entity.getRuc());
            facturaLegal.setDireccion(entity.getDireccion());
            facturaLegal.setCdc(entity.getCdc());
            facturaLegal.setIvaParcial0(entity.getIvaParcial0());
            facturaLegal.setIvaParcial5(entity.getIvaParcial5());
            facturaLegal.setIvaParcial10(entity.getIvaParcial10());
            facturaLegal.setTotalParcial0(entity.getTotalParcial0());
            facturaLegal.setTotalParcial5(entity.getTotalParcial5());
            facturaLegal.setTotalParcial10(entity.getTotalParcial10());
            facturaLegal.setTotalFinal(entity.getTotalFinal());
            facturaLegal.setDescuento(entity.getDescuento());
            // El escritorio manda la denominacion ("DOLAR") y la columna es varchar(3): sin normalizar,
            // toda factura en moneda extranjera fallaba al guardar. Un codigo desconocido queda como vino.
            String isoExtranjera = com.franco.dev.service.financiero.CodigoIsoMoneda.deDenominacion(entity.getMonedaExtranjera());
            facturaLegal.setMonedaExtranjera(isoExtranjera != null ? isoExtranjera : entity.getMonedaExtranjera());
            facturaLegal.setTipoCambio(entity.getTipoCambio());

            // Mapear fechas
            if (entity.getFecha() != null) {
                facturaLegal.setFecha(stringToDate(entity.getFecha()));
            } else {
                facturaLegal.setFecha(LocalDateTime.now());
            }

            // Mapear relaciones
            // Sin caja, reimprimir la factura (ticketEscpos) pide ANALISIS DE CAJA aun al cajero que la emitio.
            // Con venta manda la caja de la venta (como FacturaService); el cajaId del cliente, solo sin venta.
            if (ventaDeLaFactura != null && ventaDeLaFactura.getCaja() != null) {
                facturaLegal.setCaja(ventaDeLaFactura.getCaja());
            } else if (entity.getCajaId() != null) {
                pdvCajaService.findById(entity.getCajaId()).ifPresent(facturaLegal::setCaja);
            }

            if (entity.getClienteId() != null && entity.getClienteId() != 0) {
                Optional<Cliente> cliente = clienteService.findById(entity.getClienteId());
                cliente.ifPresent(facturaLegal::setCliente);
            } else if (entity.getRuc() != null && !entity.getRuc().trim().isEmpty() && entity.getNombre() != null && !entity.getNombre().trim().isEmpty() && !entity.getRuc().trim().equalsIgnoreCase("X")) {
                // SIFEN deshabilitado o carga manual de cliente nuevo
                try {
                    String rucLimpio = entity.getRuc().trim();
                    Persona persona = personaService.findByDocumento(rucLimpio);
                    // Un pasaporte (#134) no se reduce a sus digitos: "FX987654" encontraria a la persona "987654".
                    if (persona == null && !rucLimpio.matches(".*[A-Za-z].*")) {
                        String documentoNormalizado = rucLimpio.replaceAll("[^0-9]", "");
                        if (!documentoNormalizado.isEmpty()) {
                            persona = personaService.findByDocumento(documentoNormalizado);
                        }
                    }
                    
                    if (persona == null) {
                        persona = new Persona();
                        persona.setDocumento(rucLimpio);
                        persona.setNombre(entity.getNombre().trim().toUpperCase());
                        if (entity.getDireccion() != null && !entity.getDireccion().trim().isEmpty()) {
                            persona.setDireccion(entity.getDireccion().trim().toUpperCase());
                        }
                        if (entity.getEmail() != null && !entity.getEmail().trim().isEmpty()) {
                            persona.setEmail(entity.getEmail().trim().toUpperCase());
                        }
                        if (entity.getUsuarioId() != null) {
                            Optional<Usuario> usuario = usuarioService.findById(entity.getUsuarioId());
                            usuario.ifPresent(persona::setUsuario);
                        }
                        persona.setCreadoEn(LocalDateTime.now());
                        persona = personaService.save(persona);
                        log.info("Nueva Persona creada desde Factura - ID: {}, RUC: {}, Nombre: {}", persona.getId(), persona.getDocumento(), persona.getNombre());
                    }

                    Cliente cliente = clienteService.findByPersonaId(persona.getId());
                    if (cliente == null) {
                        cliente = new Cliente();
                        cliente.setPersona(persona);
                        cliente.setCreadoEn(LocalDateTime.now());
                        cliente.setVerificadoSet(false);
                        cliente.setTributa(true);
                        if (entity.getUsuarioId() != null) {
                            Optional<Usuario> usuario = usuarioService.findById(entity.getUsuarioId());
                            usuario.ifPresent(cliente::setUsuario);
                        }
                        cliente = clienteService.save(cliente);
                        log.info("Nuevo Cliente creado desde Factura - ID: {}", cliente.getId());
                    }
                    facturaLegal.setCliente(cliente);
                } catch (Exception e) {
                    log.error("Error al crear cliente manualmente desde FacturaLegal: {}", e.getMessage(), e);
                }
            }
            asignarPais(facturaLegal.getCliente(), entity.getPaisId(), entity.getUsuarioId());

            if (ventaDeLaFactura != null) {
                facturaLegal.setVenta(ventaDeLaFactura);
            }

            if (entity.getUsuarioId() != null) {
                Optional<Usuario> usuario = usuarioService
                        .findById(entity.getUsuarioId());
                usuario.ifPresent(facturaLegal::setUsuario);
            }

            // Construir lista de descriptores para el builder centralizado.
            // El builder se encarga de:
            //   - validar timbrado + sucursal + numeroFactura
            //   - resolver iva por cadena (producto/ventaItem/presentacion/descripcion) + safety net default 10
            //   - vincular producto/presentacion/ventaItem al item para FK durable
            //   - calcular parciales con descuento proporcional
            //   - generar DE SIFEN si el timbrado es electronico
            List<com.franco.dev.service.financiero.builder.FacturaLegalItemDescriptor> descriptores = new java.util.ArrayList<>();
            if (detalleList != null) {
                for (FacturaLegalItemInput in : detalleList) {
                    com.franco.dev.service.financiero.builder.FacturaLegalItemDescriptor d =
                            new com.franco.dev.service.financiero.builder.FacturaLegalItemDescriptor();
                    d.setIva(in.getIva());
                    d.setProductoId(in.getProductoId());
                    d.setVentaItemId(in.getVentaItemId());
                    d.setDescripcion(in.getDescripcion());
                    d.setPrecioUnitario(in.getPrecioUnitario());
                    d.setTotal(in.getTotal());
                    d.setCantidad(in.getCantidad() != null ? in.getCantidad().floatValue() : null);
                    d.setUnidadMedida(in.getUnidadMedida());
                    d.setUsuarioId(in.getUsuarioId());
                    descriptores.add(d);
                }
            }

            com.franco.dev.service.financiero.builder.BuildRequest buildReq =
                    new com.franco.dev.service.financiero.builder.BuildRequest(
                            facturaLegal, descriptores, pdvId.longValue(), true);

            FacturaLegal facturaLegalGuardada = facturaLegalBuilder.build(buildReq);
            TimbradoDetalle timbradoDetalle = facturaLegalGuardada.getTimbradoDetalle();

            // Si se creó o asoció un cliente a la factura y la venta no lo tiene, asociarlo a la venta también. Va
            // después de build (#221): antes, una factura que no se emitía dejaba la venta con su cliente. Con su
            // propio try/catch, como la persona: la factura ya está emitida y un error acá no puede salir como rechazo.
            try {
                // Se relee: entre el principio y acá pasan la persona, el lock y el DE.
                Venta v = facturaLegalGuardada.getVenta() != null
                        ? ventaService.findById(facturaLegalGuardada.getVenta().getId()).orElse(null) : null;
                if (v != null && facturaLegalGuardada.getCliente() != null
                        && (v.getCliente() == null || v.getCliente().getId().equals(0L))) {
                    v.setCliente(facturaLegalGuardada.getCliente());
                    ventaService.save(v);
                    log.info("Cliente asociado a la Venta ID: {}", v.getId());
                }
            } catch (Exception e) {
                log.error("No se pudo asociar el cliente a la venta de la factura legal ID: {}. "
                        + "La factura ya fue guardada y se devuelve igual.", facturaLegalGuardada.getId(), e);
            }

            // Actualizar dirección y email de la persona del cliente si existe cliente y persona.
            //
            // Va en su propio try/catch, igual que la impresión de más abajo: en este punto
            // el builder (que sí es @Transactional) ya commiteó la factura y consumió el
            // número de timbrado, pero este método no lo es. PersonaService.save() no guarda
            // localmente: sincroniza contra el central y lanza IllegalStateException si esa
            // sincronización falla. Sin este catch, esa excepción sale como GraphQLException,
            // el cliente la lee como "no se guardó la factura", reintenta, y emite una segunda
            // factura con otro número de timbrado — ninguna de las dos queda ligada a la venta.
            try {
                if (facturaLegalGuardada.getCliente() != null && facturaLegalGuardada.getCliente().getPersona() != null) {
                    Persona persona = facturaLegalGuardada.getCliente().getPersona();
                    boolean necesitaActualizar = false;

                    // Actualizar dirección si se proporciona y es diferente
                    if (entity.getDireccion() != null && !entity.getDireccion().trim().isEmpty()) {
                        String nuevaDireccion = entity.getDireccion().trim();
                        String direccionActual = persona.getDireccion() != null ? persona.getDireccion() : "";
                        if (!nuevaDireccion.equalsIgnoreCase(direccionActual)) {
                            persona.setDireccion(nuevaDireccion);
                            necesitaActualizar = true;
                        }
                    }

                    // Actualizar email si se proporciona y es diferente
                    if (entity.getEmail() != null && !entity.getEmail().trim().isEmpty()) {
                        String nuevoEmail = entity.getEmail().trim();
                        String emailActual = persona.getEmail() != null ? persona.getEmail() : "";
                        // Comparar sin considerar mayúsculas/minúsculas ya que PersonaService guarda en mayúsculas
                        if (!nuevoEmail.equalsIgnoreCase(emailActual)) {
                            persona.setEmail(nuevoEmail);
                            necesitaActualizar = true;
                        }
                    }

                    // Guardar persona actualizada si hubo cambios
                    if (necesitaActualizar) {
                        personaService.save(persona);
                        log.info("✅ Persona del cliente actualizada - ID: {}, Dirección: {}, Email: {}",
                            persona.getId(), persona.getDireccion(), persona.getEmail());
                    }
                }
            } catch (Exception e) {
                log.error("❌ No se pudo actualizar la persona del cliente de la factura legal ID: {}. "
                        + "La factura ya fue guardada y se devuelve igual.", facturaLegalGuardada.getId(), e);
                log.error("   Detalle del error: {}", e.getMessage());
            }

            // Imprimir si se solicita
            if (print != null && print && printerName != null) {
                try {
                    log.info("🖨️  Imprimiendo factura legal ID: {} en impresora: {}", facturaLegalGuardada.getId(), printerName);
                    
                    // Verificar si es moneda extranjera
                    boolean esMonedaExtranjera = facturaLegalGuardada.getMonedaExtranjera() != null 
                            && !facturaLegalGuardada.getMonedaExtranjera().trim().isEmpty()
                            && facturaLegalGuardada.getTipoCambio() != null;
                    
                    if (esMonedaExtranjera) {
                        // Imprimir en moneda extranjera
                        List<FacturaLegalItem> items = facturaLegalItemService.findByFacturaLegalId(facturaLegalGuardada.getId());
                        printTicket58mmFacturaMonedaExtranjera(facturaLegalGuardada.getVenta(), facturaLegalGuardada, 
                                items, printerName, facturaLegalGuardada.getMonedaExtranjera(), facturaLegalGuardada.getTipoCambio());
                    } else {
                        // Imprimir normal
                        printTicket58mmFactura(facturaLegalGuardada.getVenta(), facturaLegalGuardada, null, printerName);
                    }
                    
                    log.info("✅ Factura impresa exitosamente");
                    
                } catch (Exception e) {
                    log.error("❌ Error al imprimir factura legal ID: {}", facturaLegalGuardada.getId(), e);
                    log.error("   Detalle del error: {}", e.getMessage());
                    // No lanzamos excepción para no romper el guardado
                }
            }

            if (timbradoDetalle != null) {
                timbradoDetalle.setFacturaLegalId(facturaLegalGuardada.getId());
            }
            return timbradoDetalle;

        } catch (Exception e) {
            log.error("Error al guardar factura legal: {}", e.getMessage(), e);
            // Solo el motivo de una validación propia llega al cliente; el resto queda en el log.
            throw new GraphQLException("Error al guardar factura legal"
                    + (e instanceof GraphQLException ? ": " + e.getMessage() : ""), e);
        }
    }

    /**
     * Vincula una FacturaLegal ya guardada (creada antes de que la Venta existiera,
     * ej. el flujo "Finalizar con Factura" del POS) a la Venta recién persistida.
     * No recalcula ni reimprime nada, solo setea la relación.
     */
    public FacturaLegal vincularFacturaLegalAVenta(Long facturaLegalId, Long ventaId) {
        FacturaLegal facturaLegal = service.findById(facturaLegalId)
                .orElseThrow(() -> new GraphQLException("FacturaLegal no encontrada: " + facturaLegalId));
        Venta venta = ventaService.findById(ventaId)
                .orElseThrow(() -> new GraphQLException("Venta no encontrada: " + ventaId));
        facturaLegal.setVenta(venta);
        if (facturaLegal.getCliente() != null && (venta.getCliente() == null || venta.getCliente().getId().equals(0L))) {
            venta.setCliente(facturaLegal.getCliente());
            ventaService.save(venta);
        }
        return service.save(facturaLegal);
    }

    public FacturaDto crearFacturaDto(FacturaLegalInput facturaLegal,
            List<FacturaLegalItemInput> facturaLegalItemList) {
        FacturaDto facturaDto = new FacturaDto();
        if (facturaLegal.getCredito()) {
            facturaDto.setCredito("X");
            facturaDto.setContado("");

        } else {
            facturaDto.setContado("X");
            facturaDto.setCredito("");

        }
        if (facturaLegal.getNombre() != null) {
            if (facturaLegal.getNombre() != null)
                facturaDto.setNombre(facturaLegal.getNombre());
            if (facturaLegal.getRuc() != null)
                facturaDto.setRuc(facturaLegal.getRuc());
            if (facturaLegal.getDireccion() != null) {
                facturaDto.setDireccion(facturaLegal.getDireccion());
            } else {
                facturaDto.setDireccion("");
            }
        }
        facturaDto.setFecha(dateToStringShort(LocalDateTime.now()));
        Double totalIva10 = 0.0;
        Double totalIva5 = 0.0;
        Double totalIva = 0.0;
        Double totalFinal = 0.0;
        String totalEnLetras = "";
        List<VentaItemDto> ventaItemDtoList = new ArrayList<>();
        List<FacturaLegalItemInput> auxList = new ArrayList<>();

        if (facturaLegalItemList.size() > 8) {
            auxList = facturaLegalItemList.subList(8, facturaLegalItemList.size());
            facturaLegalItemList = facturaLegalItemList.subList(0, 8);
        }

        for (FacturaLegalItemInput fi : facturaLegalItemList) {
            if (fi.getIva() == 10) {
                totalIva10 += fi.getTotal() / 11;
            } else if (fi.getIva() == 5) {
                totalIva5 += fi.getTotal() / 21;
            }
            totalFinal += fi.getTotal();
            ventaItemDtoList.add(
                    new VentaItemDto(NumberFormat.getNumberInstance(Locale.GERMAN).format(fi.getCantidad().intValue()),
                            fi.getDescripcion(),
                            NumberFormat.getNumberInstance(Locale.GERMAN).format(fi.getPrecioUnitario().intValue()),
                            NumberFormat.getNumberInstance(Locale.GERMAN).format(fi.getTotal().intValue())));
        }

        totalIva = totalIva10 + totalIva5;
        totalEnLetras = numeroALetrasService.converter(totalFinal.intValue() + "", true);

        facturaDto.setTotalParcial(NumberFormat.getNumberInstance(Locale.GERMAN).format(totalFinal.intValue()));
        facturaDto.setTotal(NumberFormat.getNumberInstance(Locale.GERMAN).format(totalFinal.intValue()));
        facturaDto.setIvaParcial0(NumberFormat.getNumberInstance(Locale.GERMAN).format(totalIva10.intValue()));
        facturaDto.setIvaParcial5(NumberFormat.getNumberInstance(Locale.GERMAN).format(totalIva5.intValue()));
        facturaDto.setIvaFinal(NumberFormat.getNumberInstance(Locale.GERMAN).format(totalIva.intValue()));
        facturaDto.setTotalEnLetras(totalEnLetras);
        facturaDto.setFacturaLegalItemInputList(facturaLegalItemList);
        facturaDto.setFacturaLegalInput(facturaLegal);
        // facturaDto.setVenta(ventaService.findById(facturaLegal.getVentaId()));
        return facturaDto;
    }

    public void generarFactura(FacturaLegalInput facturaLegal, List<FacturaLegalItemInput> facturaLegalItemList,
            String printerName) {
        try {
            FacturaDto facturaDto = new FacturaDto();
            if (facturaLegal.getCredito()) {
                facturaDto.setCredito("X");
                facturaDto.setContado("");

            } else {
                facturaDto.setContado("X");
                facturaDto.setCredito("");

            }
            if (facturaLegal.getNombre() != null) {
                if (facturaLegal.getNombre() != null)
                    facturaDto.setNombre(facturaLegal.getNombre());
                if (facturaLegal.getRuc() != null)
                    facturaDto.setRuc(facturaLegal.getRuc());
                if (facturaLegal.getDireccion() != null) {
                    facturaDto.setDireccion(facturaLegal.getDireccion());
                } else {
                    facturaDto.setDireccion("");
                }
            }
            facturaDto.setFecha(dateToStringShort(LocalDateTime.now()));
            Double totalIva10 = 0.0;
            Double totalIva5 = 0.0;
            Double totalIva = 0.0;
            Double totalFinal = 0.0;
            String totalEnLetras = "";
            List<VentaItemDto> ventaItemDtoList = new ArrayList<>();
            List<FacturaLegalItemInput> auxList = new ArrayList<>();

            if (facturaLegalItemList.size() > 8) {
                auxList = facturaLegalItemList.subList(8, facturaLegalItemList.size());
                facturaLegalItemList = facturaLegalItemList.subList(0, 8);
            }

            for (FacturaLegalItemInput fi : facturaLegalItemList) {
                if (fi.getIva() == 10) {
                    totalIva10 += fi.getTotal() / 11;
                } else if (fi.getIva() == 5) {
                    totalIva5 += fi.getTotal() / 21;
                }
                totalFinal += fi.getTotal();
                ventaItemDtoList.add(new VentaItemDto(
                        NumberFormat.getNumberInstance(Locale.GERMAN).format(fi.getCantidad().intValue()),
                        fi.getDescripcion(),
                        NumberFormat.getNumberInstance(Locale.GERMAN).format(fi.getPrecioUnitario().intValue()),
                        NumberFormat.getNumberInstance(Locale.GERMAN).format(fi.getTotal().intValue())));
            }

            totalIva = totalIva10 + totalIva5;
            totalEnLetras = numeroALetrasService.converter(totalFinal.intValue() + "", true);

            facturaDto.setTotalParcial(NumberFormat.getNumberInstance(Locale.GERMAN).format(totalFinal.intValue()));
            facturaDto.setTotal(NumberFormat.getNumberInstance(Locale.GERMAN).format(totalFinal.intValue()));
            facturaDto.setIvaParcial0(NumberFormat.getNumberInstance(Locale.GERMAN).format(totalIva10.intValue()));
            facturaDto.setIvaParcial5(NumberFormat.getNumberInstance(Locale.GERMAN).format(totalIva5.intValue()));
            facturaDto.setIvaFinal(
                    NumberFormat.getNumberInstance(Locale.GERMAN).format(totalIva10.intValue() + totalIva5.intValue()));
            facturaDto.setTotalEnLetras(totalEnLetras);

            File file = ResourceUtils.getFile("classpath:factura.jrxml");
            JasperReport jasperReport = JasperCompileManager.compileReport(file.getAbsolutePath());
            JRBeanCollectionDataSource dataSource = new JRBeanCollectionDataSource(ventaItemDtoList);
            Map<String, Object> parameters = new HashMap<>();
            parameters.put("contado", facturaDto.getContado());
            parameters.put("credito", facturaDto.getCredito());
            parameters.put("fecha", facturaDto.getFecha());
            parameters.put("ivaTotal10", facturaDto.getIvaParcial10());
            parameters.put("ivaTotal5", facturaDto.getIvaParcial5());
            parameters.put("ivaTotal", facturaDto.getIvaFinal());
            parameters.put("nombre", facturaDto.getNombre());
            parameters.put("ruc", facturaDto.getRuc());
            parameters.put("totalFinal", facturaDto.getTotal());
            parameters.put("totalEnLetras", facturaDto.getTotalEnLetras());
            parameters.put("direccion", facturaDto.getDireccion());

            JasperPrint jasperPrint1 = JasperFillManager.fillReport(jasperReport, parameters, dataSource);
            jasperPrint1.setPageHeight(842);

            File file2 = ResourceUtils.getFile("classpath:factura2.jrxml");
            JasperReport jasperReport2 = JasperCompileManager.compileReport(file.getAbsolutePath());
            JRBeanCollectionDataSource dataSource2 = new JRBeanCollectionDataSource(ventaItemDtoList);
            Map<String, Object> parameters2 = new HashMap<>();
            parameters2.put("contado", facturaDto.getContado());
            parameters2.put("credito", facturaDto.getCredito());
            parameters2.put("fecha", facturaDto.getFecha());
            parameters2.put("ivaTotal", facturaDto.getIvaFinal());
            parameters2.put("nombre", facturaDto.getNombre());
            parameters2.put("ruc", facturaDto.getRuc());
            parameters2.put("totalFinal", facturaDto.getTotal());
            parameters2.put("totalEnLetras", facturaDto.getTotalEnLetras());
            parameters2.put("direccion", facturaDto.getDireccion());

            JasperPrint jasperPrint2 = JasperFillManager.fillReport(jasperReport2, parameters2, dataSource2);

            JRPrintPage page2 = jasperPrint2.getPages().get(0);
            List<JRPrintElement> elements = page2.getElements();

            for (JRPrintElement e : elements) {
                e.setY(e.getY() + 403);
                jasperPrint1.getPages().get(0).addElement(e);
            }

            // OutputStream output;
            // output = new FileOutputStream(new
            // File("/Users/gabfranck/Desktop/prueba.pdf"));
            // JasperExportManager.exportReportToPdfStream(jasperPrint1, output);

            printFactura(jasperPrint1, printerName);
            if (auxList.size() > 0)
                generarFactura(facturaLegal, auxList, printerName);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void printFactura(JasperPrint jasperPrint, String printerName) throws GraphQLException {
        PrintRequestAttributeSet printRequestAttributeSet = new HashPrintRequestAttributeSet();
        printRequestAttributeSet.add(MediaSizeName.ISO_A4);
        if (jasperPrint.getOrientationValue() == net.sf.jasperreports.engine.type.OrientationEnum.LANDSCAPE) {
            printRequestAttributeSet.add(OrientationRequested.LANDSCAPE);
        } else {
            printRequestAttributeSet.add(OrientationRequested.PORTRAIT);
        }

        JRPrintServiceExporter exporter = new JRPrintServiceExporter();
        SimplePrintServiceExporterConfiguration configuration = new SimplePrintServiceExporterConfiguration();
        configuration.setPrintRequestAttributeSet(printRequestAttributeSet);
        configuration.setDisplayPageDialog(false);
        configuration.setDisplayPrintDialog(false);

        exporter.setExporterInput(new SimpleExporterInput(jasperPrint));
        exporter.setConfiguration(configuration);

        PrintService printService = PrinterOutputStream.getPrintServiceByName(printerName);

        if (printService != null) {
            try {
                exporter.exportReport();
            } catch (JRException e) {
                e.printStackTrace();
            }
        } else {
            System.out.println("You did not set the printer!");
        }
    }

    public void generarFacturaAutoImpreso(Venta venta, Cobro cobro, List<VentaItem> ventaItemList,
            List<CobroDetalleInput> cobroDetalleList, Boolean reimpresion, String printerName, String local,
            FacturaLegalInput facturaLegal) throws Exception {
        Sucursal sucursal = null;
        PrintService selectedPrintService = null;
        PrintService[] printServices = PrintServiceLookup.lookupPrintServices(null, null);
        for (PrintService printer : printServices) {
            if (printer.getName().equals(printerName)) {
                selectedPrintService = printer;
            }
        }

        if (sucursal == null) {
            sucursal = sucursalService.sucursalActual();
        }

        Double descuento = 0.0;
        Double aumento = 0.0;
        Double vueltoGs = 0.0;
        Double vueltoRs = 0.0;
        Double vueltoDs = 0.0;
        Double pagadoGs = 0.0;
        Double pagadoRs = 0.0;
        Double pagadoDs = 0.0;
        for (CobroDetalleInput cdi : cobroDetalleList) {
            if (cdi.getAumento()) {
                aumento += cdi.getValor() * cdi.getCambio();
            }
            if (cdi.getDescuento()) {
                aumento += cdi.getValor() * cdi.getCambio();
            }
            if (cdi.getVuelto()) {
                if (cdi.getMonedaId() == 1) {
                    vueltoGs = cdi.getValor();
                }
                if (cdi.getMonedaId() == 2) {
                    vueltoRs = cdi.getValor();
                }
                if (cdi.getMonedaId() == 3) {
                    vueltoDs = cdi.getValor();
                }
            }
        }

        if (selectedPrintService == null) {
            // Antes escribia en el campo compartido: la salida de otra impresion, o ninguna.
            throw new GraphQLException("No se encontro la impresora " + printerName);
        }
        PrinterOutputStream salida = new PrinterOutputStream(selectedPrintService);

        // creating the EscPosImage, need buffered image and algorithm.
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
        // Styles
        Style center = new Style().setJustification(EscPosConst.Justification.Center);

        BufferedImage imageBufferedImage = ImageIO.read(new File(imageService.storageDirectoryPath + "logo.png"));
        imageBufferedImage = resize(imageBufferedImage, 200, 100);
        BitImageWrapper imageWrapper = new BitImageWrapper();
        EscPos escpos = null;
        escpos = new EscPos(salida);
        Bitonal algorithm = new BitonalThreshold();
        EscPosImage escposImage = new EscPosImage(new CoffeeImageImpl(imageBufferedImage), algorithm);
        imageWrapper.setJustification(EscPosConst.Justification.Center);
        escpos.feed(5);
        escpos.write(imageWrapper, escposImage);
        escpos.writeLF(center, "Av. Paraguay c/ 30 de julio");
        escpos.writeLF(center, "Salto del Guairá");
        if (reimpresion == true) {
            escpos.writeLF(center.setBold(true), "REIMPRESION");
        }
        if (sucursal != null) {
            escpos.writeLF(center, "Suc: " + sucursal.getNombre());
        }
        if (local != null) {
            escpos.writeLF(center, "Local: " + local);
        }
        escpos.writeLF(center.setBold(true), "Venta: " + venta.getId());

        if (venta.getUsuario().getPersona().getNombre().length() > 23) {
            escpos.writeLF("Cajero: " + venta.getUsuario().getPersona().getNombre().substring(0, 23));

        } else {
            escpos.writeLF("Cajero: " + venta.getUsuario().getPersona().getNombre());
        }

        escpos.writeLF("Fecha: " + venta.getCreadoEn().format(formatter));
        escpos.writeLF("--------------------------------");

        String lineaCliente = lineaCliente(venta.getCliente());
        if (lineaCliente != null) {
            escpos.writeLF(lineaCliente);
        }
        escpos.writeLF("Producto");
        escpos.writeLF("Cant    P.U                 P.T");
        escpos.writeLF("--------------------------------");
        // Una sola consulta para todos los items: dentro del cobro, una por item serian N.
        Map<Long, List<String>> lineasLote = loteTicketService.lineasDeVentaItems(ventaItemList);
        for (VentaItem vi : ventaItemList) {
            String cantidad = vi.getCantidad().intValue() + " (" + vi.getPresentacion().getCantidad() + ")";
            // log.info(vi.getProducto().getDescripcion());
            escpos.writeLF(vi.getProducto().getDescripcion());
            escpos.write(new Style().setBold(true), cantidad);
            String valorUnitario = NumberFormat.getNumberInstance(Locale.GERMAN)
                    .format(PrecioCobrado.de(vi).intValue());
            String valorTotal = String
                    .valueOf(PrecioCobrado.de(vi).intValue() * vi.getCantidad().intValue());
            for (int i = 10; i > cantidad.length(); i--) {
                escpos.write(" ");
            }
            escpos.write(valorUnitario);
            for (int i = 20 - valorUnitario.length(); i > valorTotal.length(); i--) {
                escpos.write(" ");
            }
            escpos.writeLF(NumberFormat.getNumberInstance(Locale.GERMAN)
                    .format(PrecioCobrado.de(vi).intValue() * vi.getCantidad().intValue()));
            loteTicketService.escribir(escpos, lineasLote.get(vi.getId()));
        }
        escpos.writeLF("--------------------------------");
        String valorGs = NumberFormat.getNumberInstance(Locale.GERMAN).format(venta.getTotalGs().intValue());
        for (int i = 22; i > valorGs.length(); i--) {
            escpos.write(" ");
        }
        escpos.writeLF(valorGs);
        // log.info(valorGs);
        escpos.write("Total Rs: ");
        String valorRs = TicketFormato.formatearTotalMoneda(venta.getTotalRs(), null);
        for (int i = 22; i > valorGs.length(); i--) {
            escpos.write(" ");
        }
        escpos.writeLF(valorRs);
        escpos.write("Total Ds: ");
        // String valorDs = NumberFormat.getNumberInstance(new Locale("sk",
        // "SK")).format(venta.getTotalDs());
        String valorDs = TicketFormato.formatearTotalMoneda(venta.getTotalDs(), null);
        for (int i = 22; i > valorGs.length(); i--) {
            escpos.write(" ");
        }
        escpos.writeLF(valorDs);
        if (sucursal != null && sucursal.getNroDelivery() != null) {
            escpos.write(center, "Delivery? Escaneá el código qr o escribinos al ");
            escpos.writeLF(center, sucursal.getNroDelivery());
        }
        // escpos.write(qrCode.setSize(5).setJustification(EscPosConst.Justification.Center),
        // "wa.me/595986128000");
        escpos.feed(1);
        escpos.writeLF(center.setBold(true), "GRACIAS POR LA PREFERENCIA");
        escpos.feed(5);
        // Cierra su propia salida (no el campo, que puede ser de otra impresion). Sin esperarEnvio no espera ni tira.
        escpos.close();
    }

    /**
     * Linea "Cliente: " del ticket de 58 mm (32 columnas): el nombre recortado a 22 caracteres solo si es mas largo.
     * {@code null} si no hay cliente o no tiene nombre: el ticket sale sin esa linea.
     */
    static String lineaCliente(Cliente cliente) {
        if (cliente == null || cliente.getPersona() == null || cliente.getPersona().getNombre() == null) {
            return null;
        }
        String nombre = cliente.getPersona().getNombre();
        return "Cliente: " + (nombre.length() > 22 ? nombre.substring(0, 22) : nombre);
    }

    public Boolean imprimirFacturasPorCaja(Long id, String printerName, Long sucId) {
        pdvCajaService.exigirAccesoACaja(id);
        Boolean ok = false;
        List<FacturaLegal> facturaLegalList = service.findByCajaId(id);
        Integer count = 0;
        for (FacturaLegal fl : facturaLegalList) {
            count++;
            List<FacturaLegalItem> facturaLegalItemList = facturaLegalItemService.findByFacturaLegalId(fl.getId());
            List<FacturaLegalItemInput> facturaLegalItemInputList = new ArrayList<>();
            ModelMapper m = new ModelMapper();
            FacturaLegalInput input = m.map(fl, FacturaLegalInput.class);
            input.setClienteId(fl.getCliente().getId());
            if (fl.getCaja() != null)
                input.setCajaId(fl.getCaja().getId());
            if (fl.getVenta() != null)
                input.setVentaId(fl.getVenta().getId());
            input.setUsuarioId(fl.getUsuario().getId());
            input.setTimbradoDetalleId(fl.getTimbradoDetalle().getId());
            for (FacturaLegalItem flItem : facturaLegalItemList) {
                ModelMapper i = new ModelMapper();
                FacturaLegalItemInput itemInput = i.map(flItem, FacturaLegalItemInput.class);
                if (flItem.getUsuario() != null)
                    itemInput.setUsuarioId(flItem.getUsuario().getId());
                if (flItem.getVentaItem() != null)
                    itemInput.setVentaItemId(flItem.getVentaItem().getId());
                if (flItem.getFacturaLegal() != null)
                    itemInput.setFacturaLegalId(flItem.getFacturaLegal().getId());
                facturaLegalItemInputList.add(itemInput);
            }
            Boolean continuar = true;
            if (facturaLegalList.size() == count) {
                continuar = false;
            }
            try {
                generarFacturaAutoImpreso(fl.getVenta() != null ? fl.getVenta() : null, null,
                        new ArrayList<>(), new ArrayList<>(), continuar, printerName,
                        fl.getTimbradoDetalle().getPuntoDeVenta().getNombre(), input);
                fl.setViaTributaria(true);
                // propagacionService.propagarEntidad(fl, TipoEntidad.FACTURA);
                ok = true;
            } catch (Exception e) {
                log.error("Error al imprimir factura legal ID: {}", fl.getId(), e);
            }
        }
        return ok;
    }

    public Boolean reimprimirFacturaLegal(Long id, Long sucId, String printerName) {
        FacturaLegal facturaLegal = service.findById(id).orElse(null);
        List<FacturaLegalItem> facturaLegalItemList = facturaLegalItemService.findByFacturaLegalId(id);
        try {
            // Verificar si es moneda extranjera
            boolean esMonedaExtranjera = facturaLegal.getMonedaExtranjera() != null 
                    && !facturaLegal.getMonedaExtranjera().trim().isEmpty()
                    && facturaLegal.getTipoCambio() != null;
            
            // Reimpresion: espera a que el ticket salga para poder avisar si no (#213).
            if (esMonedaExtranjera) {
                printTicket58mmFacturaMonedaExtranjera(facturaLegal.getVenta(), facturaLegal,
                        facturaLegalItemList, printerName, facturaLegal.getMonedaExtranjera(), facturaLegal.getTipoCambio(),
                        null, true);
            } else {
                printTicket58mmFactura(facturaLegal.getVenta(), facturaLegal, facturaLegalItemList, printerName, null, true);
            }
            return true;
        } catch (Exception e) {
            log.warn("No se pudo reimprimir la factura legal {}: {}", id, e.getMessage(), e);
        }
        return false;
    }

    public void printTicket58mmFactura(Venta venta, FacturaLegal facturaLegal,
            List<FacturaLegalItem> facturaLegalItemList, String printerName) throws Exception {
        printTicket58mmFactura(venta, facturaLegal, facturaLegalItemList, printerName, null);
    }

    /**
     * Con {@code destino != null} la factura se escribe ahi y NO se busca impresora: es la impresion
     * desde el cliente (el desktop recibe los bytes y los imprime en su impresora local). Con
     * {@code destino == null} hace exactamente lo de siempre.
     */
    public void printTicket58mmFactura(Venta venta, FacturaLegal facturaLegal,
            List<FacturaLegalItem> facturaLegalItemList, String printerName, OutputStream destino) throws Exception {
        printTicket58mmFactura(venta, facturaLegal, facturaLegalItemList, printerName, destino, false);
    }

    /**
     * Con {@code esperarEnvio} el cierre espera a que CUPS tome el trabajo y tira {@link IOException} si
     * no salio (reimpresion). Sin el, cierra como siempre: la venta imprime dentro de su transaccion (#213).
     */
    public void printTicket58mmFactura(Venta venta, FacturaLegal facturaLegal,
            List<FacturaLegalItem> facturaLegalItemList, String printerName, OutputStream destino,
            boolean esperarEnvio) throws Exception {

        if (facturaLegalItemList == null) {
            facturaLegalItemList = facturaLegalItemService.findByFacturaLegalId(facturaLegal.getId());
        }

        PrintService printService = destino == null ? PrinterOutputStream.getPrintServiceByName(printerName) : null;
        Sucursal sucursal = sucursalService.findById(facturaLegal.getSucursalId()).orElse(null);
        Delivery delivery = null;
        if (venta != null)
            delivery = venta.getDelivery();
        Double descuento = facturaLegal.getDescuento() != null ? facturaLegal.getDescuento() : 0.0;
        
        // Si el descuento es NULL o 0, intentar calcularlo desde el cobro_detalle
        if ((descuento == null || descuento == 0.0) && venta != null && venta.getCobro() != null) {
            // Misma cuenta que la factura y el ticket simple (AjusteCobro): tolera cambio NULL.
            descuento = cobroDetalleService.ajusteDe(venta.getCobro(), null).getNeto();
            log.warn("⚠️ Descuento calculado desde cobro_detalle para factura legal ID: {} = {}", facturaLegal.getId(), descuento);
        }
        
        Double aumento = 0.0; // Los aumentos se manejan como descuentos negativos
        Double vueltoGs = 0.0;
        Double vueltoRs = 0.0;
        Double vueltoDs = 0.0;
        Double pagadoGs = 0.0;
        Double pagadoRs = 0.0;
        Double pagadoDs = 0.0;
        // Usar los datos ya calculados en FacturaLegal
        Double totalFinal = facturaLegal.getTotalFinal();
        Double totalIva10 = facturaLegal.getIvaParcial10();
        Double totalIva5 = facturaLegal.getIvaParcial5();
        Double totalIva = totalIva10 + totalIva5;
        Double precioDeliveryGs = 0.0;
        Double precioDeliveryRs = 0.0;
        Double precioDeliveryDs = 0.0;
        // Divisor seguro (ver VentaItemGraphQL): evita NPE / división por cero
        // cuando REAL/DÓLAR no tienen cotización registrada. No frena la venta.
        Double cambioRs = cambioService.findLastValorEnGsByMonedaIdOrDefault(Long.valueOf(2), 1.0);
        Double cambioDs = cambioService.findLastValorEnGsByMonedaIdOrDefault(Long.valueOf(3), 1.0);
        
        // Obtener instancias de las monedas para usar getAbreviatura()
        Moneda monedaGs = monedaService.findById(Long.valueOf(1)).orElse(null);
        Moneda monedaRs = monedaService.findById(Long.valueOf(2)).orElse(null);
        Moneda monedaDs = monedaService.findById(Long.valueOf(3)).orElse(null);

        if (delivery != null) {
            precioDeliveryGs = delivery.getPrecio().getValor();
            precioDeliveryRs = precioDeliveryGs / cambioRs;
            precioDeliveryDs = precioDeliveryGs / cambioDs;
        }

        if (destino != null || printService != null) {
            OutputStream salida = destino != null ? destino : salidaA(printService, esperarEnvio);
            // creating the EscPosImage, need buffered image and algorithm.
            // Styles
            Style center = new Style().setJustification(EscPosConst.Justification.Center);
            Style factura = new Style().setJustification(EscPosConst.Justification.Center)
                    .setFontSize(Style.FontSize._1, Style.FontSize._1);

            BufferedImage imageBufferedImage = ImageIO.read(new File(imageService.storageDirectoryPath + "logo.png"));
            imageBufferedImage = resize(imageBufferedImage, 200, 100);
            BitImageWrapper imageWrapper = new BitImageWrapper();
            EscPos escpos = new EscPos(salida);
            Bitonal algorithm = new BitonalThreshold();
            EscPosImage escposImage = new EscPosImage(new CoffeeImageImpl(imageBufferedImage), algorithm);
            imageWrapper.setJustification(EscPosConst.Justification.Center);
            escpos.writeLF("--------------------------------");
            escpos.write(imageWrapper, escposImage);
            escpos.writeLF(factura, facturaLegal.getTimbradoDetalle().getTimbrado().getRazonSocial().toUpperCase());
            escpos.writeLF(factura, "RUC: " + facturaLegal.getTimbradoDetalle().getTimbrado().getRuc());
            escpos.writeLF(factura, "Timbrado: " + facturaLegal.getTimbradoDetalle().getTimbrado().getNumero());

            // Si el timbrado es electronico, no se imprime la fecha de inicio y fin
            if (!Boolean.TRUE.equals(facturaLegal.getTimbradoDetalle().getTimbrado().getIsElectronico())) {
                escpos.writeLF(factura, "De "
                        + facturaLegal.getTimbradoDetalle().getTimbrado().getFechaInicio()
                                .format(impresionService.shortDate)
                        + " a "
                        + facturaLegal.getTimbradoDetalle().getTimbrado().getFechaFin()
                                .format(impresionService.shortDate));
            }

            Long numeroFacturaAux = Long.valueOf(facturaLegal.getNumeroFactura());
            StringBuilder numeroFacturaString = new StringBuilder();
            for (int i = 7; i > numeroFacturaAux.toString().length(); i--) {
                numeroFacturaString.append("0");
            }
            if (facturaLegal.getNumeroFactura() != null) {
                numeroFacturaString.append(facturaLegal.getNumeroFactura());
            } else {
                numeroFacturaString.append(numeroFacturaAux.toString());
            }
            escpos.writeLF(factura, "Nro: " + sucursal.getCodigoEstablecimientoFactura() + "-"
                    + facturaLegal.getTimbradoDetalle().getPuntoExpedicion() + "-" + numeroFacturaString.toString());
            escpos.writeLF(center, "Condicion: " + (facturaLegal.getCredito() == false ? "Contado" : "Crédito"));

            if (sucursal != null) {
                escpos.writeLF(center, "Suc: " + sucursal.getNombre());
                if (sucursal.getCiudad() != null) {
                    escpos.writeLF(center, sucursal.getCiudad().getDescripcion());
                    if (sucursal.getDireccion() != null) {
                        escpos.writeLF(center, sucursal.getNombre() + " - " + sucursal.getDireccion());
                    }
                }
            }
            if (venta != null)
                escpos.writeLF(center.setBold(true), "Venta: " + venta.getId());
            if (delivery != null) {
                escpos.writeLF(center, "Modo: Delivery");
            }
            if (venta != null && venta.getUsuario() != null) {
                escpos.writeLF("Cajero: " + venta.getUsuario().getPersona().getNombre());
            }

            escpos.writeLF("Fecha: " + facturaLegal.getCreadoEn().format(shortDateTime));
            escpos.writeLF("--------------------------------");

            String nombreCliente = facturaLegal.getNombre().toUpperCase();
            nombreCliente = nombreCliente.replace("Ñ", "N")
                    .replace("Á", "A")
                    .replace("É", "E")
                    .replace("Í", "I")
                    .replace("Ó", "O")
                    .replace("Ú", "U");
            escpos.writeLF("Cliente: " + nombreCliente);

            if (facturaLegal.getRuc() != null) {
                if (!facturaLegal.getRuc().contains("-")) {
                    facturaLegal.setRuc(facturaLegal.getRuc() + getDigitoVerificadorString(facturaLegal.getRuc()));
                }
                ;
            }

            escpos.writeLF("CI/RUC: " + facturaLegal.getRuc());
            if (facturaLegal.getDireccion() != null)
                escpos.writeLF("Dir: " + facturaLegal.getDireccion());

            escpos.writeLF("--------------------------------");

            escpos.writeLF("Producto");
            escpos.writeLF("Cant  IVA   P.U              P.T");
            escpos.writeLF("--------------------------------");
            // Una sola consulta para todos los items: dentro del cobro, una por item serian N.
            // Las claves son ids de venta_item, no de item de factura.
            Map<Long, List<String>> lineasLote = loteTicketService.lineasDeFacturaItems(facturaLegalItemList);
            for (FacturaLegalItem vi : facturaLegalItemList) {
                // Prioridad 1: IVA del item directamente
                Integer iva = vi.getIva();
                
                // Prioridad 2: IVA del producto vinculado directamente
                if (iva == null && vi.getProducto() != null) {
                    iva = vi.getProducto().getIva();
                }
                // Prioridad 3: IVA del producto a través de la presentación
                else if (iva == null && vi.getPresentacion() != null) {
                    iva = vi.getPresentacion().getProducto().getIva();
                }
                
                // Fallback: lookup producto por descripcion (UPPER+TRIM) si iva todavia null.
                if (iva == null && vi.getDescripcion() != null) {
                    List<Producto> matches = productoService.findByDescripcionNormalized(vi.getDescripcion());
                    if (matches.size() == 1 && matches.get(0).getIva() != null) {
                        iva = matches.get(0).getIva();
                    }
                }
                if (iva == null) {
                    log.warn("IVA no resoluble al imprimir ticket para item desc='{}', default 10", vi.getDescripcion());
                    iva = 10;
                }
                
                // Construir string de cantidad con unidad de medida si está disponible
                String cantidadStr;
                if (vi.getUnidadMedida() != null && !vi.getUnidadMedida().trim().isEmpty() && !vi.getUnidadMedida().equalsIgnoreCase("Unidad")) {
                    cantidadStr = vi.getCantidad().intValue() + " " + vi.getUnidadMedida() + " (" + vi.getCantidad() + ") " + iva + "%";
                } else {
                    cantidadStr = vi.getCantidad().intValue() + " (" + vi.getCantidad() + ") " + iva + "%";
                }
                
                escpos.writeLF(vi.getDescripcion() != null ? vi.getDescripcion().toUpperCase() : "");
                escpos.write(new Style().setBold(true), cantidadStr);
                String valorUnitario = NumberFormat.getNumberInstance(Locale.GERMAN)
                        .format(vi.getPrecioUnitario().intValue());
                String valorTotal = NumberFormat.getNumberInstance(Locale.GERMAN).format(vi.getTotal().intValue());
                for (int i = 14; i > cantidadStr.length(); i--) {
                    escpos.write(" ");
                }
                escpos.write(valorUnitario);
                for (int i = 16 - valorUnitario.length(); i > valorTotal.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorTotal);
                if (vi.getVentaItem() != null) {
                    loteTicketService.escribir(escpos, lineasLote.get(vi.getVentaItem().getId()));
                }
            }
            // escpos.writeLF("--------------------------------");

            // Sección de totales comentada - ahora se muestra por moneda abajo
            // // Mostrar desglose de descuento si existe
            // if (descuento > 0) {
            //     Double totalSinDescuento = totalFinal + descuento;
            //     escpos.write("Total parcial: ");
            //     String totalParcialGs = NumberFormat.getNumberInstance(Locale.GERMAN).format(totalSinDescuento);
            //     for (int i = 17; i > totalParcialGs.length(); i--) {
            //         escpos.write(" ");
            //     }
            //     escpos.writeLF(totalParcialGs);
            //
            //     escpos.write("Descuento: ");
            //     String descuentoGs = NumberFormat.getNumberInstance(Locale.GERMAN).format(descuento);
            //     for (int i = 21; i > descuentoGs.length(); i--) {
            //         escpos.write(" ");
            //     }
            //     escpos.writeLF(descuentoGs);
            // }
            //
            // escpos.write("Total Gs: ");
            // String valorGs = NumberFormat.getNumberInstance(Locale.GERMAN).format(totalFinal);
            // for (int i = 22; i > valorGs.length(); i--) {
            //     escpos.write(" ");
            // }
            // escpos.writeLF(new Style().setBold(true), valorGs);

            // Nueva sección de totales por moneda
            escpos.writeLF("------------Totales-------------");
            // Header: 4 (moneda) + 9 (Parcial) + 9 (Desc.) + 10 (Final) = 32
            escpos.write("   "); // 4 espacios para moneda
            escpos.write("   Parcial"); // 7 chars
            escpos.write("    "); // 2 espacios = 9 total
            // La factura guarda el aumento como descuento negativo: aca va con su nombre y sin signo.
            escpos.write(descuento < 0 ? " Aum." : "Desc."); // 5 chars
            escpos.write("     "); // 4 espacios = 9 total
            escpos.writeLF("Final"); // 5 chars
            
            // Calcular total parcial sin descuento sumando los totales de los items
            // Los items en FacturaLegalItem tienen los precios originales sin descuento aplicado
            Double totalParcialGs = 0.0;
            for (FacturaLegalItem item : facturaLegalItemList) {
                totalParcialGs += item.getTotal();
            }
            
            // Si hay delivery, sumarlo también
            if (delivery != null && delivery.getPrecio() != null) {
                totalParcialGs += delivery.getPrecio().getValor();
            }
            
            // Si no hay items o el cálculo da 0, usar totalFinal + descuento como fallback
            if (totalParcialGs == 0.0 || Math.abs(totalParcialGs - (totalFinal + descuento)) > 1.0) {
                // Si hay descuento, el totalFinal ya tiene el descuento aplicado proporcionalmente
                // Entonces totalParcial = totalFinal + descuento solo si el descuento fue aplicado proporcionalmente
                // Como fallback, usamos esta lógica
                totalParcialGs = totalFinal + descuento;
            }
            Double totalParcialRs = totalParcialGs / cambioRs;
            Double totalParcialDs = totalParcialGs / cambioDs;
            
            Double descuentoRs = Math.abs(descuento) / cambioRs;
            Double descuentoDs = Math.abs(descuento) / cambioDs;
            
            Double totalFinalRs = totalFinal / cambioRs;
            Double totalFinalDs = totalFinal / cambioDs;
            
            // Línea de Guaraníes
            escpos.write(monedaGs != null ? monedaGs.getAbreviatura() + ". " : "Gs. ");
            String parcialGsStr = NumberFormat.getNumberInstance(Locale.GERMAN).format(totalParcialGs.intValue());
            int espaciosParcialGs = 9 - parcialGsStr.length();
            for (int i = 0; i < espaciosParcialGs; i++) {
                escpos.write(" ");
            }
            escpos.write(parcialGsStr);
            
            String descGsStr = NumberFormat.getNumberInstance(Locale.GERMAN).format(descuento < 0
                    ? Math.round(Math.abs(descuento)) : descuento.intValue()); // el aumento en Rs/Us da Gs con decimales
            int espaciosDescGs = 9 - descGsStr.length();
            for (int i = 0; i < espaciosDescGs; i++) {
                escpos.write(" ");
            }
            escpos.write(descGsStr);
            
            String finalGsStr = NumberFormat.getNumberInstance(Locale.GERMAN).format(totalFinal.intValue());
            int espaciosFinalGs = 10 - finalGsStr.length();
            for (int i = 0; i < espaciosFinalGs; i++) {
                escpos.write(" ");
            }
            escpos.writeLF(finalGsStr);
            
            // Línea de Reales
            escpos.write(monedaRs != null ? monedaRs.getAbreviatura() + ". " : "Rs. ");
            String parcialRsStr = String.format(Locale.GERMAN, "%.2f", totalParcialRs);
            int espaciosParcialRs = 9 - parcialRsStr.length();
            for (int i = 0; i < espaciosParcialRs; i++) {
                escpos.write(" ");
            }
            escpos.write(parcialRsStr);
            
            String descRsStr = String.format(Locale.GERMAN, "%.2f", descuentoRs);
            int espaciosDescRs = 9 - descRsStr.length();
            for (int i = 0; i < espaciosDescRs; i++) {
                escpos.write(" ");
            }
            escpos.write(descRsStr);
            
            String finalRsStr = String.format(Locale.GERMAN, "%.2f", totalFinalRs);
            int espaciosFinalRs = 10 - finalRsStr.length();
            for (int i = 0; i < espaciosFinalRs; i++) {
                escpos.write(" ");
            }
            escpos.writeLF(finalRsStr);
            
            // Línea de Dólares
            escpos.write(monedaDs != null ? monedaDs.getAbreviatura() + ". " : "Us. ");
            String parcialDsStr = String.format(Locale.GERMAN, "%.2f", totalParcialDs);
            int espaciosParcialDs = 9 - parcialDsStr.length();
            for (int i = 0; i < espaciosParcialDs; i++) {
                escpos.write(" ");
            }
            escpos.write(parcialDsStr);
            
            String descDsStr = String.format(Locale.GERMAN, "%.2f", descuentoDs);
            int espaciosDescDs = 9 - descDsStr.length();
            for (int i = 0; i < espaciosDescDs; i++) {
                escpos.write(" ");
            }
            escpos.write(descDsStr);
            
            String finalDsStr = String.format(Locale.GERMAN, "%.2f", totalFinalDs);
            int espaciosFinalDs = 10 - finalDsStr.length();
            for (int i = 0; i < espaciosFinalDs; i++) {
                escpos.write(" ");
            }
            escpos.writeLF(finalDsStr);

            // agregar cobro detalle por moneda
            if (venta != null && venta.getCobro() != null) {
                List<CobroDetalle> cobroDetalleList = cobroDetalleService.findByCobroId(venta.getCobro().getId());
                
                // Filtrar solo pagos y vueltos, ignorar descuentos y aumentos
                List<CobroDetalle> pagosYVueltos = new ArrayList<>();
                for (CobroDetalle cd : cobroDetalleList) {
                    // Una linea de aumento marcada tambien como vuelto (deliverys 2022-2024) no es vuelto: el
                    // aumento ya va en los totales y contarla aca lo mostraria dos veces.
                    if ((cd.getPago() != null && cd.getPago()) || (cd.getVuelto() != null && cd.getVuelto() && !Boolean.TRUE.equals(cd.getAumento()))) {
                        pagosYVueltos.add(cd);
                    }
                }
                
                if (!pagosYVueltos.isEmpty()) {
                    // Agrupar por moneda
                    Map<Long, List<CobroDetalle>> porMoneda = new LinkedHashMap<>();
                    for (CobroDetalle cd : pagosYVueltos) {
                        Long monedaId = cd.getMoneda().getId();
                        if (!porMoneda.containsKey(monedaId)) {
                            porMoneda.put(monedaId, new ArrayList<>());
                        }
                        porMoneda.get(monedaId).add(cd);
                    }
                    
                    escpos.writeLF("------------Detalles------------");
                    // Header con columnas Pago y Vuelto (total 32 caracteres)
                    // Distribución: 4 (moneda) + 18 (pago) + 10 (vuelto) = 32
                    escpos.write("    ");  // espacios para columna moneda (4 chars)
                    escpos.write("          Pago");  // (4 chars)
                    for (int i = 0; i < 8; i++) {  // espacios para completar columna pago (10 chars)
                        escpos.write(" ");
                    }
                    escpos.writeLF("Vuelto");  // (6 chars + los que quedan = 14 chars totales para título vuelto)
                    
                    // Procesar cada moneda
                    for (Map.Entry<Long, List<CobroDetalle>> entry : porMoneda.entrySet()) {
                        List<CobroDetalle> detallesMoneda = entry.getValue();
                        
                        // Agrupar pagos por forma de pago para esta moneda, sumando los repetidos
                        // (ej. dos pagos en efectivo van en una sola linea con el total cobrado)
                        List<PagosTicketAgrupador.PagoAgrupado> pagosPorFormaPago =
                                PagosTicketAgrupador.agrupar(detallesMoneda);
                        Double vueltoTotal = 0.0;

                        for (CobroDetalle cd : detallesMoneda) {
                            if (cd.getVuelto() != null && cd.getVuelto() && !Boolean.TRUE.equals(cd.getAumento())) {
                                vueltoTotal += cd.getValor();
                            }
                        }
                        
                        // Imprimir cada pago
                        // Distribución de 32 caracteres: 4 (moneda) + 18 (pago) + 10 (vuelto)
                        int lineasPago = 0;
                        for (PagosTicketAgrupador.PagoAgrupado pago : pagosPorFormaPago) {
                            String simboloMoneda = pago.getMoneda() != null ? pago.getMoneda().getAbreviatura() + "." : "N/A";
                            
                            // Obtener abreviatura de forma de pago
                            String abrevFormaPago = pago.getFormaPago() != null ? pago.getFormaPago().getAbreviatura() : "N/A";
                            
                            // Formatear valor del pago
                            String valorPagoStr;
                            if (pago.getMoneda().getId() == 1) { // Guaraníes
                                valorPagoStr = NumberFormat.getNumberInstance(Locale.GERMAN).format(pago.getValor().intValue());
                            } else { // Otras monedas (con decimales)
                                valorPagoStr = String.format(Locale.GERMAN, "%.2f", pago.getValor());
                            }
                            valorPagoStr = valorPagoStr + " (" + abrevFormaPago + ")";
                            
                            // Columna 1: Moneda (4 caracteres)
                            escpos.write(simboloMoneda);
                            for (int i = simboloMoneda.length(); i < 4; i++) {
                                escpos.write(" ");
                            }
                            
                            // Columna 2: Pago (18 caracteres, alineado a derecha)
                            int espaciosPago = 18 - valorPagoStr.length();
                            for (int i = 0; i < espaciosPago; i++) {
                                escpos.write(" ");
                            }
                            escpos.write(valorPagoStr);
                            
                            // Columna 3: Vuelto (10 caracteres, alineado a derecha)
                            if (lineasPago == 0) {
                                String valorVueltoStr;
                                if (vueltoTotal != 0) {
                                    // Usar valor absoluto del vuelto (puede venir negativo de la BD)
                                    Double vueltoAbsoluto = Math.abs(vueltoTotal);
                                    if (pago.getMoneda().getId() == 1) { // Guaraníes
                                        valorVueltoStr = NumberFormat.getNumberInstance(Locale.GERMAN).format(vueltoAbsoluto.intValue());
                                    } else { // Otras monedas (con decimales)
                                        valorVueltoStr = String.format(Locale.GERMAN, "%.2f", vueltoAbsoluto);
                                    }
                                } else {
                                    valorVueltoStr = "0";
                                }
                                int espaciosVuelto = 10 - valorVueltoStr.length();
                                for (int i = 0; i < espaciosVuelto; i++) {
                                    escpos.write(" ");
                                }
                                escpos.writeLF(valorVueltoStr);
                            } else {
                                // Para líneas subsiguientes, dejar vacío
                                escpos.writeLF("");
                            }
                            
                            lineasPago++;
                        }
                        
                        // Si solo hay vuelto sin pago (caso raro pero por si acaso)
                        if (pagosPorFormaPago.isEmpty() && vueltoTotal != 0) {
                            CobroDetalle primerDetalle = detallesMoneda.get(0);
                            String simboloMoneda = primerDetalle.getMoneda() != null ? primerDetalle.getMoneda().getAbreviatura() + "." : "N/A";
                            
                            // Columna 1: Moneda (4 caracteres)
                            escpos.write(simboloMoneda);
                            for (int i = simboloMoneda.length(); i < 4; i++) {
                                escpos.write(" ");
                            }
                            
                            // Columna 2: Pago vacía (18 caracteres)
                            for (int i = 0; i < 18; i++) {
                                escpos.write(" ");
                            }
                            
                            // Columna 3: Vuelto (10 caracteres, alineado a derecha)
                            // Usar valor absoluto del vuelto (puede venir negativo de la BD)
                            Double vueltoAbsoluto = Math.abs(vueltoTotal);
                            String valorVueltoStr;
                            if (primerDetalle.getMoneda().getId() == 1) {
                                valorVueltoStr = NumberFormat.getNumberInstance(Locale.GERMAN).format(vueltoAbsoluto.intValue());
                            } else {
                                valorVueltoStr = String.format(Locale.GERMAN, "%.2f", vueltoAbsoluto);
                            }
                            int espaciosVuelto = 10 - valorVueltoStr.length();
                            for (int i = 0; i < espaciosVuelto; i++) {
                                escpos.write(" ");
                            }
                            escpos.writeLF(valorVueltoStr);
                        }
                    }
                }
            }

            escpos.writeLF("--------Liquidacion IVA---------");
            escpos.write("Gravadas 10%:");
            String totalIva10S = NumberFormat.getNumberInstance(Locale.GERMAN).format(totalIva10.intValue());
            for (int i = 19; i > totalIva10S.length(); i--) {
                escpos.write(" ");
            }
            escpos.writeLF(totalIva10S);
            escpos.write("Gravadas 5%: ");
            String totalIva5S = NumberFormat.getNumberInstance(Locale.GERMAN).format(totalIva5.intValue());
            for (int i = 19; i > totalIva5S.length(); i--) {
                escpos.write(" ");
            }
            escpos.writeLF(totalIva5S);
            escpos.write("Exentas:     ");
            String totalIva0S = NumberFormat.getNumberInstance(Locale.GERMAN)
                    .format(facturaLegal.getTotalParcial0().intValue());
            for (int i = 19; i > totalIva0S.length(); i--) {
                escpos.write(" ");
            }
            escpos.writeLF(totalIva0S);
            String totalFinalIvaS = NumberFormat.getNumberInstance(Locale.GERMAN).format(totalIva.intValue());
            escpos.write("Total IVA:   ");
            for (int i = 19; i > totalFinalIvaS.length(); i--) {
                escpos.write(" ");
            }
            escpos.writeLF(totalFinalIvaS);
            // escpos.writeLF("--------Liquidación IVA---------");
            // escpos.write("Gravadas 10%:");
            // Double totalIvaFinal = totalIva10 + totalIva5;
            // String totalIvaFinalS =
            // NumberFormat.getNumberInstance(Locale.GERMAN).format(totalIvaFinal.intValue());
            // for (int i = 19; i > totalIvaFinalS.length(); i--) {
            // escpos.write(" ");
            // }
            // escpos.writeLF(iva10s);
            // escpos.write("Gravadas 5%: ");
            // for (int i = 19; i > 1; i--) {
            // escpos.write(" ");
            // }
            // escpos.writeLF("0");

            escpos.writeLF("--------------------------------");
            // vamos a reemplazar este sector por el codigo cdc
            // if (sucursal != null && sucursal.getNroDelivery() != null) {
            // escpos.write(center, "Delivery? Escaneá el código qr o escribinos al ");
            // escpos.writeLF(center, sucursal.getNroDelivery());
            // }
            // if (sucursal.getNroDelivery() != null) {
            // escpos.write(qrCode.setSize(5).setJustification(EscPosConst.Justification.Center),
            // "wa.me/" + sucursal.getNroDelivery());
            // }
            // Generar CDC directamente usando la función generarCdc
            if (facturaLegal.getTimbradoDetalle().getTimbrado().getIsElectronico() != null
                    && facturaLegal.getTimbradoDetalle().getTimbrado().getIsElectronico()) {

                DocumentoElectronico documentoElectronico = documentoElectronicoService
                        .findByFacturaLegalIdAndSucursalId(facturaLegal.getId(), facturaLegal.getSucursalId());

                String cdc = documentoElectronico.getCdc();

                // Generar URL del QR para SIFEN
                String urlQr = documentoElectronico.getUrlQr();

                // Imprimir QR como imagen generada por ZXing
                if (urlQr != null) {
                    try {
                        BufferedImage qrImage = QRCodeImageGenerator.generateQRCodeImage(urlQr, 250, 250);

                        // Preparar la imagen para la impresión ESC/POS, reutilizando las variables
                        // existentes
                        imageWrapper.setJustification(EscPosConst.Justification.Center);
                        escposImage = new EscPosImage(new CoffeeImageImpl(qrImage), algorithm);

                        // Enviar la imagen a la impresora
                        escpos.write(imageWrapper, escposImage);
                        escpos.feed(1);

                    } catch (Exception e) {
                        log.error("No se pudo generar o imprimir la imagen del código QR. URL: {}", urlQr, e);
                        escpos.writeLF(center, "ERROR: No se pudo generar el código QR.");
                        escpos.writeLF(center, "URL de consulta:");
                        escpos.writeLF(center, urlQr);
                        escpos.feed(1);
                    }
                }

                // Texto requerido por SIFEN debajo del QR
                escpos.writeLF(center,
                        "Consulte la validez de esta Factura Electronica con el numero de CDC impreso abajo en:");
                escpos.writeLF(center, "https://ekuatia.set.gov.py/consultas");

                // Formatear CDC en grupos de 4 dígitos
                if (cdc != null) {
                    String cdcFormateado = cdc.replaceAll("\\s+", "");
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < cdcFormateado.length(); i += 4) {
                        if (i > 0)
                            sb.append(" ");
                        sb.append(cdcFormateado.substring(i, Math.min(i + 4, cdcFormateado.length())));
                    }
                    escpos.writeLF(center, sb.toString());
                }

                escpos.writeLF(center,
                        "ESTE DOCUMENTO ES UNA REPRESENTACION GRAFICA DE UN DOCUMENTO ELECTRONICO (XML)");
                escpos.writeLF("--------------------------------");
            }
            escpos.feed(1);
            escpos.writeLF(center.setBold(true), "GRACIAS POR LA PREFERENCIA");
            // escpos.writeLF("--------------------------------");
            // escpos.write( "Conservar este papel ");
            escpos.feed(5);
            // Cierra la salida de este request (no el campo, que puede ser de otro). Con esperarEnvio avisa si no salio.
            escpos.close();
        }
    }

    /** Salida propia de esta impresion; con {@code esperarEnvio}, su cierre confirma que el ticket salio. */
    private static PrinterOutputStream salidaA(PrintService impresora, boolean esperarEnvio) throws IOException {
        PrinterOutputStream salida = new PrinterOutputStream(impresora);
        if (esperarEnvio) {
            salida.esperarEnvio();
        }
        return salida;
    }

    /**
     * Imprime un ticket de factura de 58mm en moneda extranjera.
     * Todos los valores se muestran convertidos a la moneda extranjera seleccionada.
     * 
     * @param venta La venta asociada (opcional)
     * @param facturaLegal La factura legal a imprimir
     * @param facturaLegalItemList Lista de items de la factura
     * @param printerName Nombre de la impresora
     * @param monedaExtranjera Código de moneda extranjera (ej: "USD", "EUR")
     * @param tipoCambio Tipo de cambio utilizado
     */
    /**
     * El ticket-factura en la moneda de la factura: el de moneda extranjera si la factura la tiene (moneda
     * por modulo, fase 4), si no el de siempre. Lo usan la venta con ticket y el delivery.
     */
    public void imprimirTicketFactura(Venta venta, FacturaLegal facturaLegal, List<FacturaLegalItem> items,
            String printerName, OutputStream destino) throws Exception {
        if (facturaLegal != null && facturaLegal.getMonedaExtranjera() != null
                && !facturaLegal.getMonedaExtranjera().trim().isEmpty()
                && facturaLegal.getTipoCambio() != null && facturaLegal.getTipoCambio() > 0) {
            printTicket58mmFacturaMonedaExtranjera(venta, facturaLegal, items, printerName,
                    facturaLegal.getMonedaExtranjera(), facturaLegal.getTipoCambio(), destino);
        } else {
            printTicket58mmFactura(venta, facturaLegal, items, printerName, destino);
        }
    }

    public void printTicket58mmFacturaMonedaExtranjera(Venta venta, FacturaLegal facturaLegal,
            List<FacturaLegalItem> facturaLegalItemList, String printerName, String monedaExtranjera, Double tipoCambio) throws Exception {
        printTicket58mmFacturaMonedaExtranjera(venta, facturaLegal, facturaLegalItemList, printerName, monedaExtranjera,
                tipoCambio, null);
    }

    /**
     * Con {@code destino != null} la factura se escribe ahi y NO se busca impresora: es la impresion
     * desde el cliente (el desktop recibe los bytes y los imprime en su impresora local). Con
     * {@code destino == null} hace exactamente lo de siempre.
     */
    public void printTicket58mmFacturaMonedaExtranjera(Venta venta, FacturaLegal facturaLegal,
            List<FacturaLegalItem> facturaLegalItemList, String printerName, String monedaExtranjera, Double tipoCambio,
            OutputStream destino) throws Exception {
        printTicket58mmFacturaMonedaExtranjera(venta, facturaLegal, facturaLegalItemList, printerName, monedaExtranjera,
                tipoCambio, destino, false);
    }

    /** Igual que la anterior; {@code esperarEnvio} como en {@link #printTicket58mmFactura}. */
    public void printTicket58mmFacturaMonedaExtranjera(Venta venta, FacturaLegal facturaLegal,
            List<FacturaLegalItem> facturaLegalItemList, String printerName, String monedaExtranjera, Double tipoCambio,
            OutputStream destino, boolean esperarEnvio) throws Exception {

        if (facturaLegalItemList == null) {
            facturaLegalItemList = facturaLegalItemService.findByFacturaLegalId(facturaLegal.getId());
        }

        PrintService printService = destino == null ? PrinterOutputStream.getPrintServiceByName(printerName) : null;
        Sucursal sucursal = sucursalService.findById(facturaLegal.getSucursalId()).orElse(null);
        Delivery delivery = null;
        if (venta != null)
            delivery = venta.getDelivery();
        Double descuento = facturaLegal.getDescuento() != null ? facturaLegal.getDescuento() : 0.0;
        
        // Si el descuento es NULL o 0, intentar calcularlo desde el cobro_detalle
        if ((descuento == null || descuento == 0.0) && venta != null && venta.getCobro() != null) {
            // Misma cuenta que la factura y el ticket simple (AjusteCobro): tolera cambio NULL.
            descuento = cobroDetalleService.ajusteDe(venta.getCobro(), null).getNeto();
            log.warn("⚠️ Descuento calculado desde cobro_detalle para factura legal ID: {} (moneda extranjera) = {}", facturaLegal.getId(), descuento);
        }
        
        // Convertir todos los valores a moneda extranjera
        Double totalFinal = facturaLegal.getTotalFinal();
        Double totalIva10 = facturaLegal.getIvaParcial10();
        Double totalIva5 = facturaLegal.getIvaParcial5();
        Double totalIva = totalIva10 + totalIva5;
        
        // Calcular total parcial sin descuento sumando los totales de los items
        // Los items en FacturaLegalItem tienen los precios originales sin descuento aplicado
        Double totalParcialGs = 0.0;
        for (FacturaLegalItem item : facturaLegalItemList) {
            totalParcialGs += item.getTotal();
        }
        
        // Si hay delivery, sumarlo también
        if (delivery != null && delivery.getPrecio() != null) {
            totalParcialGs += delivery.getPrecio().getValor();
        }
        
        // Si no hay items o el cálculo da 0, usar totalFinal + descuento como fallback
        if (totalParcialGs == 0.0 || Math.abs(totalParcialGs - (totalFinal + descuento)) > 1.0) {
            // Si hay descuento, el totalFinal ya tiene el descuento aplicado proporcionalmente
            // Entonces totalParcial = totalFinal + descuento solo si el descuento fue aplicado proporcionalmente
            // Como fallback, usamos esta lógica
            totalParcialGs = totalFinal + descuento;
        }
        Double totalParcialExtranjera = totalParcialGs / tipoCambio;
        Double totalFinalExtranjera = totalFinal / tipoCambio;
        Double descuentoExtranjera = descuento / tipoCambio;
        Double totalIva10Extranjera = totalIva10 / tipoCambio;
        Double totalIva5Extranjera = totalIva5 / tipoCambio;
        Double totalIvaExtranjera = totalIva / tipoCambio;
        Double totalParcial0Extranjera = (facturaLegal.getTotalParcial0() != null ? facturaLegal.getTotalParcial0() : 0.0) / tipoCambio;

        if (destino != null || printService != null) {
            OutputStream salida = destino != null ? destino : salidaA(printService, esperarEnvio);
            // Styles
            Style center = new Style().setJustification(EscPosConst.Justification.Center);
            Style factura = new Style().setJustification(EscPosConst.Justification.Center)
                    .setFontSize(Style.FontSize._1, Style.FontSize._1);

            EscPos escpos = new EscPos(salida);
            BitImageWrapper imageWrapper = new BitImageWrapper();
            Bitonal algorithm = new BitonalThreshold();
            
            escpos.writeLF("--------------------------------");
            escpos.writeLF(factura, facturaLegal.getTimbradoDetalle().getTimbrado().getRazonSocial().toUpperCase());
            escpos.writeLF(factura, "RUC: " + facturaLegal.getTimbradoDetalle().getTimbrado().getRuc());
            escpos.writeLF(factura, "Timbrado: " + facturaLegal.getTimbradoDetalle().getTimbrado().getNumero());

            // Si el timbrado es electronico, no se imprime la fecha de inicio y fin
            if (!Boolean.TRUE.equals(facturaLegal.getTimbradoDetalle().getTimbrado().getIsElectronico())) {
                escpos.writeLF(factura, "De "
                        + facturaLegal.getTimbradoDetalle().getTimbrado().getFechaInicio()
                                .format(impresionService.shortDate)
                        + " a "
                        + facturaLegal.getTimbradoDetalle().getTimbrado().getFechaFin()
                                .format(impresionService.shortDate));
            }

            Long numeroFacturaAux = Long.valueOf(facturaLegal.getNumeroFactura());
            StringBuilder numeroFacturaString = new StringBuilder();
            for (int i = 7; i > numeroFacturaAux.toString().length(); i--) {
                numeroFacturaString.append("0");
            }
            if (facturaLegal.getNumeroFactura() != null) {
                numeroFacturaString.append(facturaLegal.getNumeroFactura());
            } else {
                numeroFacturaString.append(numeroFacturaAux.toString());
            }
            escpos.writeLF(factura, "Nro: " + sucursal.getCodigoEstablecimientoFactura() + "-"
                    + facturaLegal.getTimbradoDetalle().getPuntoExpedicion() + "-" + numeroFacturaString.toString());
            escpos.writeLF(center, "Condicion: " + (facturaLegal.getCredito() == false ? "Contado" : "Crédito"));
            
            // Mostrar cambio utilizado
            escpos.writeLF(center.setBold(true), "Cambio: " + 
                String.format(Locale.GERMAN, "%,.0f", tipoCambio) + " Gs/" + monedaExtranjera.toUpperCase());

            if (sucursal != null) {
                escpos.writeLF(center, "Suc: " + sucursal.getNombre());
                if (sucursal.getCiudad() != null) {
                    escpos.writeLF(center, sucursal.getCiudad().getDescripcion());
                    if (sucursal.getDireccion() != null) {
                        escpos.writeLF(center, sucursal.getNombre() + " - " + sucursal.getDireccion());
                    }
                }
            }
            if (venta != null)
                escpos.writeLF(center.setBold(true), "Venta: " + venta.getId());
            if (delivery != null) {
                escpos.writeLF(center, "Modo: Delivery");
            }
            if (venta != null && venta.getUsuario() != null) {
                escpos.writeLF("Cajero: " + venta.getUsuario().getPersona().getNombre());
            }

            escpos.writeLF("Fecha: " + facturaLegal.getCreadoEn().format(shortDateTime));
            escpos.writeLF("--------------------------------");

            String nombreCliente = facturaLegal.getNombre().toUpperCase();
            nombreCliente = nombreCliente.replace("Ñ", "N")
                    .replace("Á", "A")
                    .replace("É", "E")
                    .replace("Í", "I")
                    .replace("Ó", "O")
                    .replace("Ú", "U");
            escpos.writeLF("Cliente: " + nombreCliente);

            if (facturaLegal.getRuc() != null) {
                if (!facturaLegal.getRuc().contains("-")) {
                    facturaLegal.setRuc(facturaLegal.getRuc() + getDigitoVerificadorString(facturaLegal.getRuc()));
                }
            }

            escpos.writeLF("CI/RUC: " + facturaLegal.getRuc());
            if (facturaLegal.getDireccion() != null)
                escpos.writeLF("Dir: " + facturaLegal.getDireccion());

            escpos.writeLF("--------------------------------");

            escpos.writeLF("Producto");
            escpos.writeLF("Cant  IVA   P.U              P.T");
            escpos.writeLF("--------------------------------");
            // Una sola consulta para todos los items: dentro del cobro, una por item serian N.
            // Las claves son ids de venta_item, no de item de factura.
            Map<Long, List<String>> lineasLote = loteTicketService.lineasDeFacturaItems(facturaLegalItemList);
            for (FacturaLegalItem vi : facturaLegalItemList) {
                // Prioridad 1: IVA del item directamente
                Integer iva = vi.getIva();
                
                // Prioridad 2: IVA del producto vinculado directamente
                if (iva == null && vi.getProducto() != null) {
                    iva = vi.getProducto().getIva();
                }
                // Prioridad 3: IVA del producto a través de la presentación
                else if (iva == null && vi.getPresentacion() != null) {
                    iva = vi.getPresentacion().getProducto().getIva();
                }
                
                // Fallback: lookup producto por descripcion (UPPER+TRIM) si iva todavia null.
                if (iva == null && vi.getDescripcion() != null) {
                    List<Producto> matches = productoService.findByDescripcionNormalized(vi.getDescripcion());
                    if (matches.size() == 1 && matches.get(0).getIva() != null) {
                        iva = matches.get(0).getIva();
                    }
                }
                if (iva == null) {
                    log.warn("IVA no resoluble al imprimir ticket para item desc='{}', default 10", vi.getDescripcion());
                    iva = 10;
                }
                
                // Construir string de cantidad con unidad de medida si está disponible
                String cantidadStr;
                if (vi.getUnidadMedida() != null && !vi.getUnidadMedida().trim().isEmpty() && !vi.getUnidadMedida().equalsIgnoreCase("Unidad")) {
                    cantidadStr = vi.getCantidad().intValue() + " " + vi.getUnidadMedida() + " (" + vi.getCantidad() + ") " + iva + "%";
                } else {
                    cantidadStr = vi.getCantidad().intValue() + " (" + vi.getCantidad() + ") " + iva + "%";
                }
                
                escpos.writeLF(vi.getDescripcion() != null ? vi.getDescripcion().toUpperCase() : "");
                escpos.write(new Style().setBold(true), cantidadStr);
                
                // Convertir precios a moneda extranjera
                Double precioUnitarioExtranjera = vi.getPrecioUnitario() / tipoCambio;
                Double totalItemExtranjera = vi.getTotal() / tipoCambio;
                
                // Formatear con 2-3 decimales según necesidad
                String valorUnitario = formatearMonedaExtranjera(precioUnitarioExtranjera);
                String valorTotal = formatearMonedaExtranjera(totalItemExtranjera);
                
                for (int i = 14; i > cantidadStr.length(); i--) {
                    escpos.write(" ");
                }
                escpos.write(valorUnitario);
                for (int i = 16 - valorUnitario.length(); i > valorTotal.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorTotal);
                if (vi.getVentaItem() != null) {
                    loteTicketService.escribir(escpos, lineasLote.get(vi.getVentaItem().getId()));
                }
            }

            // Sección de totales en moneda extranjera
            escpos.writeLF("------------Totales-------------");
            escpos.write("   "); // 4 espacios para moneda
            escpos.write("   Parcial"); // 7 chars
            escpos.write("    "); // 2 espacios = 9 total
            // La factura guarda el aumento como descuento negativo: aca va con su nombre y sin signo.
            escpos.write(descuento < 0 ? " Aum." : "Desc."); // 5 chars
            escpos.write("     "); // 4 espacios = 9 total
            escpos.writeLF("Final"); // 5 chars
            
            // Línea de moneda extranjera
            escpos.write(monedaExtranjera.toUpperCase() + ". ");
            String parcialExtStr = formatearMonedaExtranjera(totalParcialExtranjera);
            int espaciosParcialExt = 9 - parcialExtStr.length();
            for (int i = 0; i < espaciosParcialExt; i++) {
                escpos.write(" ");
            }
            escpos.write(parcialExtStr);
            
            String descExtStr = formatearMonedaExtranjera(Math.abs(descuentoExtranjera));
            int espaciosDescExt = 9 - descExtStr.length();
            for (int i = 0; i < espaciosDescExt; i++) {
                escpos.write(" ");
            }
            escpos.write(descExtStr);
            
            String finalExtStr = formatearMonedaExtranjera(totalFinalExtranjera);
            int espaciosFinalExt = 10 - finalExtStr.length();
            for (int i = 0; i < espaciosFinalExt; i++) {
                escpos.write(" ");
            }
            escpos.writeLF(finalExtStr);

            // Sección de liquidación IVA en moneda extranjera
            escpos.writeLF("--------Liquidacion IVA---------");
            escpos.write("Gravadas 10%:");
            String totalIva10ExtS = formatearMonedaExtranjera(totalIva10Extranjera);
            for (int i = 19; i > totalIva10ExtS.length(); i--) {
                escpos.write(" ");
            }
            escpos.writeLF(totalIva10ExtS);
            escpos.write("Gravadas 5%: ");
            String totalIva5ExtS = formatearMonedaExtranjera(totalIva5Extranjera);
            for (int i = 19; i > totalIva5ExtS.length(); i--) {
                escpos.write(" ");
            }
            escpos.writeLF(totalIva5ExtS);
            escpos.write("Exentas:     ");
            String totalIva0ExtS = formatearMonedaExtranjera(totalParcial0Extranjera);
            for (int i = 19; i > totalIva0ExtS.length(); i--) {
                escpos.write(" ");
            }
            escpos.writeLF(totalIva0ExtS);
            String totalFinalIvaExtS = formatearMonedaExtranjera(totalIvaExtranjera);
            escpos.write("Total IVA:   ");
            for (int i = 19; i > totalFinalIvaExtS.length(); i--) {
                escpos.write(" ");
            }
            escpos.writeLF(totalFinalIvaExtS);

            escpos.writeLF("--------------------------------");
            
            // Generar CDC si es documento electrónico
            if (facturaLegal.getTimbradoDetalle().getTimbrado().getIsElectronico() != null
                    && facturaLegal.getTimbradoDetalle().getTimbrado().getIsElectronico()) {

                DocumentoElectronico documentoElectronico = documentoElectronicoService
                        .findByFacturaLegalIdAndSucursalId(facturaLegal.getId(), facturaLegal.getSucursalId());

                String cdc = documentoElectronico.getCdc();
                String urlQr = documentoElectronico.getUrlQr();

                // Imprimir QR como imagen generada por ZXing
                if (urlQr != null) {
                    try {
                        BufferedImage qrImage = QRCodeImageGenerator.generateQRCodeImage(urlQr, 250, 250);

                        imageWrapper.setJustification(EscPosConst.Justification.Center);
                        EscPosImage escposImage = new EscPosImage(new CoffeeImageImpl(qrImage), algorithm);

                        escpos.write(imageWrapper, escposImage);
                        escpos.feed(1);

                    } catch (Exception e) {
                        log.error("No se pudo generar o imprimir la imagen del código QR. URL: {}", urlQr, e);
                        escpos.writeLF(center, "ERROR: No se pudo generar el código QR.");
                        escpos.writeLF(center, "URL de consulta:");
                        escpos.writeLF(center, urlQr);
                        escpos.feed(1);
                    }
                }

                escpos.writeLF(center,
                        "Consulte la validez de esta Factura Electronica con el numero de CDC impreso abajo en:");
                escpos.writeLF(center, "https://ekuatia.set.gov.py/consultas");

                if (cdc != null) {
                    String cdcFormateado = cdc.replaceAll("\\s+", "");
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < cdcFormateado.length(); i += 4) {
                        if (i > 0)
                            sb.append(" ");
                        sb.append(cdcFormateado.substring(i, Math.min(i + 4, cdcFormateado.length())));
                    }
                    escpos.writeLF(center, sb.toString());
                }

                escpos.writeLF(center,
                        "ESTE DOCUMENTO ES UNA REPRESENTACION GRAFICA DE UN DOCUMENTO ELECTRONICO (XML)");
                escpos.writeLF("--------------------------------");
            }
            escpos.feed(1);
            escpos.writeLF(center.setBold(true), "GRACIAS POR LA PREFERENCIA");
            escpos.feed(5);
            // Cierra la salida de este request (no el campo, que puede ser de otro). Con esperarEnvio avisa si no salio.
            escpos.close();
        }
    }

    /**
     * Formatea un valor en moneda extranjera con 2 decimales si no tiene más,
     * o 3 decimales redondeando hacia arriba si tiene más.
     * 
     * @param valor El valor a formatear
     * @return String formateado con 2 o 3 decimales según necesidad
     */
    private String formatearMonedaExtranjera(Double valor) {
        if (valor == null || valor.isNaN() || valor.isInfinite()) {
            return "0.00";
        }
        
        // Usar BigDecimal para precisión
        BigDecimal valorBD = BigDecimal.valueOf(valor);
        
        // Redondear a 2 decimales
        BigDecimal valor2Dec = valorBD.setScale(2, RoundingMode.HALF_UP);
        
        // Verificar si el valor tiene más de 2 decimales significativos
        // Si el valor original es diferente al redondeado a 2 decimales por más de 0.005,
        // significa que tiene decimales significativos más allá de 2
        BigDecimal diferencia = valorBD.subtract(valor2Dec).abs();
        BigDecimal umbral = new BigDecimal("0.005"); // Mitad del último decimal de 2 cifras
        
        // Si la diferencia es mayor al umbral, usar 3 decimales redondeando hacia arriba
        if (diferencia.compareTo(umbral) > 0) {
            // Tiene más decimales significativos, usar 3 decimales redondeando hacia arriba
            BigDecimal valor3Dec = valorBD.setScale(3, RoundingMode.UP);
            return String.format(Locale.GERMAN, "%.3f", valor3Dec.doubleValue());
        } else {
            // No tiene más decimales significativos, usar 2 decimales
            return String.format(Locale.GERMAN, "%.2f", valor2Dec.doubleValue());
        }
    }

    // Métodos CDC movidos a SifenService

    /**
     * El código de seguridad de los documentos electrónicos (campo dCodSeg) tiene
     * como objetivo asegurar la privacidad de los documentos emitidos, debe ser
     * generado por el contribuyente emisor, conforme a las siguientes condiciones:
     * • Debe ser un número positivo de 9 dígitos.
     * • Aleatorio.
     * • Debe ser distinto para cada DE y generado por un algoritmo de complejidad
     * suficiente para evitar la reproducción del valor.
     * • Rango NO SECUENCIAL entre 000000001 y 999999999.
     * • No tener relación con ninguna información específica o directa del DE o del
     * emisor de manera a garantizar su seguridad.
     * • No debe ser igual al número de documento campo dNumDoc.
     * • En caso de ser un número de menos de 9 dígitos completar con 0 a la
     * izquierda.
     */
    Integer getTipoContribuyente(Cliente cliente) {
        return cliente.getTipoContribuyente();
    }

    // Resolvers para campos de documento electrónico
    public DocumentoElectronico documentoElectronico(FacturaLegal facturaLegal) {
        if (facturaLegal != null && facturaLegal.getId() != null && facturaLegal.getSucursalId() != null) {
            return documentoElectronicoService.findByFacturaLegalIdAndSucursalId(facturaLegal.getId(),
                    facturaLegal.getSucursalId());
        }
        return null;
    }

    public Boolean tieneDocumentoElectronico(FacturaLegal facturaLegal) {
        return facturaLegal.tieneDocumentoElectronico();
    }

    /**
     * Genera un documento electrónico completo para una factura legal.
     * Este método utiliza la librería SIFEN para generar el CDC, URL QR y XML
     * firmado.
     *
     * @param facturaLegalId El ID de la factura legal
     * @param sucId          El ID de la sucursal
     * @return La factura legal actualizada con la información del documento
     *         electrónico
     */
    public FacturaLegal generarDocumentoElectronico(Long facturaLegalId, Long sucId) {
        try {

            // Verificar que la factura legal existe y pertenece a la sucursal
            FacturaLegal facturaLegal = service.findById(facturaLegalId)
                    .orElseThrow(() -> new RuntimeException("Factura legal no encontrada con ID: " + facturaLegalId));

            if (!facturaLegal.getSucursalId().equals(sucId)) {
                throw new RuntimeException("La factura legal no pertenece a la sucursal especificada");
            }

            // Generar el documento electrónico
            // FacturaLegal facturaActualizada = service.generarDocumentoElectronico(facturaLegal);

            // TODO: Implementar la lógica para generar el documento electrónico
            FacturaLegal facturaActualizada = null;
            return facturaActualizada;

        } catch (Exception e) {
            log.error("Error al generar documento electrónico para factura legal ID: {}", facturaLegalId, e);
            throw new RuntimeException("Error al generar documento electrónico: " + e.getMessage(), e);
        }
    }

    /**
     * El pais decide como se declara el receptor en SIFEN (#134). Se graba en la persona del cliente, nueva o ya
     * existente, solo si todavia no tiene (ver PersonaService.asignarPais); nulo no la cambia.
     */
    private void asignarPais(Cliente cliente, Long paisId, Long usuarioId) {
        if (paisId == null || cliente == null) return;
        personaService.asignarPais(cliente.getPersona(), paisService.findById(paisId).orElse(null), usuarioId);
    }
}
