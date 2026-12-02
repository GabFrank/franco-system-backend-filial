package com.franco.dev.graphql.operaciones;

import com.franco.dev.service.operaciones.TicketMonedaVenta;
import java.math.BigDecimal;
import com.franco.dev.service.operaciones.MonedaVenta;
import com.franco.dev.domain.EmbebedPrimaryKey;
import com.franco.dev.domain.empresarial.Sucursal;
import com.franco.dev.domain.financiero.FacturaLegal;
import com.franco.dev.domain.financiero.FormaPago;
import com.franco.dev.domain.financiero.Moneda;
import com.franco.dev.domain.financiero.VentaCredito;
import com.franco.dev.domain.operaciones.Cobro;
import com.franco.dev.domain.operaciones.CobroDetalle;
import com.franco.dev.domain.operaciones.Delivery;
import com.franco.dev.domain.operaciones.Venta;
import com.franco.dev.domain.operaciones.VentaItem;
import com.franco.dev.domain.operaciones.enums.DeliveryEstado;
import com.franco.dev.domain.operaciones.enums.VentaEstado;
import com.franco.dev.graphql.financiero.FacturaLegalGraphQL;
import com.franco.dev.graphql.financiero.FacturaLegalItemGraphQL;
import com.franco.dev.graphql.financiero.VentaCreditoGraphQL;
import com.franco.dev.graphql.financiero.input.FacturaLegalInput;
import com.franco.dev.graphql.financiero.input.FacturaLegalItemInput;
import com.franco.dev.graphql.financiero.input.VentaCreditoCuotaInput;
import com.franco.dev.graphql.financiero.input.VentaCreditoInput;
import com.franco.dev.graphql.operaciones.input.CobroDetalleInput;
import com.franco.dev.graphql.operaciones.input.CobroInput;
import com.franco.dev.graphql.operaciones.input.DeliveryInput;
import com.franco.dev.graphql.operaciones.input.SorteoClienteInput;
import com.franco.dev.graphql.operaciones.input.VentaInput;
import com.franco.dev.graphql.operaciones.input.VentaItemInput;
import com.franco.dev.service.empresarial.SucursalService;
import com.franco.dev.service.financiero.*;
import com.franco.dev.service.financiero.builder.VentaNoFacturableException;
import com.franco.dev.service.impresion.ImpresionService;
import com.franco.dev.service.impresion.PagosTicketAgrupador;
import com.franco.dev.service.operaciones.CobroDetalleService;
import com.franco.dev.service.operaciones.AjusteCobro;
import com.franco.dev.service.operaciones.PrecioCobrado;
import com.franco.dev.service.operaciones.LoteTicketService;
import com.franco.dev.service.operaciones.CobroService;
import com.franco.dev.service.operaciones.DeliveryService;
import com.franco.dev.service.operaciones.VentaDuplicadaCacheService;
import com.franco.dev.service.operaciones.VentaItemService;
import com.franco.dev.service.operaciones.VentaService;
import com.franco.dev.service.personas.ClienteService;
import com.franco.dev.service.personas.UsuarioService;
import com.franco.dev.service.productos.PresentacionService;
import com.franco.dev.service.productos.ProductoService;
import com.franco.dev.service.reports.TicketReportService;
import com.franco.dev.service.impresion.dto.SorteoTicketDto;
import com.franco.dev.service.sorteo.SorteoParticipacionService;
import com.franco.dev.service.utils.ImageService;
import com.franco.dev.service.utils.PrintingService;
import com.franco.dev.utilitarios.print.PagareTicket;
import com.franco.dev.utilitarios.print.escpos.EscPos;
import com.franco.dev.utilitarios.print.escpos.EscPosConst;
import com.franco.dev.utilitarios.print.escpos.Style;
import com.franco.dev.utilitarios.print.escpos.barcode.QRCode;
import com.franco.dev.utilitarios.print.escpos.image.*;
import com.franco.dev.utilitarios.print.output.PrinterOutputStream;
import com.franco.dev.service.seguridad.AuditorUsuarioId;
import graphql.GraphQLException;
import graphql.kickstart.tools.GraphQLMutationResolver;
import graphql.kickstart.tools.GraphQLQueryResolver;
import org.modelmapper.ModelMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import javax.imageio.ImageIO;
import javax.print.PrintService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

import static java.util.Locale.GERMAN;

import static com.franco.dev.service.utils.PrintingService.resize;
import static com.franco.dev.utilitarios.StringUtils.removeAccents;

@Component
public class VentaGraphQL implements GraphQLQueryResolver, GraphQLMutationResolver {

    @Autowired
    private AuditorUsuarioId auditorUsuarioId;

    /** Precios reservados para clientes: solo por convenio o con factura a un cliente habilitado. */
    @Autowired
    private com.franco.dev.service.productos.PrecioReservadoValidador precioReservadoValidador;

    @Autowired
    private com.franco.dev.eventos.EventoEmisor eventoEmisor;

    public static final DecimalFormat df = new DecimalFormat("#,###.##");
    private static final Logger log = LoggerFactory.getLogger(VentaGraphQL.class);
    @Autowired
    public VentaItemGraphQL ventaItemGraphQL;
    @Autowired
    public CobroGraphQL cobroGraphQL;
    /** Politica de facturacion de la sucursal; reemplaza a la property facturaCountDown (issue #127). */
    @Autowired
    private ConfiguracionFacturacionLector configuracionFacturacionLector;
    /** Decide el comprobante de cada venta y lleva el contador que antes era un campo de este resolver. */
    @Autowired
    private PoliticaFacturacionService politicaFacturacionService;
    @Autowired
    private VentaService service;
    @Autowired
    private VentaItemService ventaItemService;
    /** Resuelve las lineas de lote que van debajo de cada item. */
    @Autowired
    private LoteTicketService loteTicketService;
    @Autowired
    private UsuarioService usuarioService;
    @Autowired
    private ClienteService clienteService;
    @Autowired
    private FormaPagoService formaPagoService;
    @Autowired
    private PdvCajaService pdvCajaService;
    @Autowired
    private com.franco.dev.service.seguridad.RolSesionService rolSesionService;
    @Autowired
    private TicketReportService ticketReportService;
    @Autowired
    private ImageService imageService;
    @Autowired
    private SucursalService sucursalService;
    @Autowired
    private MovimientoCajaService movimientoCajaService;
    @Autowired
    private ProductoService productoService;
    @Autowired
    private PrintingService printingService;
    @Autowired
    private ImpresionService impresionService;
    @Autowired
    private FacturaService facturaService;
    @Autowired
    private PresentacionService presentacionService;
    @Autowired
    private Environment env;
    @Autowired
    private FacturaLegalGraphQL facturaLegalGraphQL;
    @Autowired
    private FacturaLegalService facturaLegalService;
    @Autowired
    private FacturaLegalItemGraphQL facturaLegalItemGraphQL;
    @Autowired
    private TopeDescuentoFacturaValidator topeDescuentoValidator;
    @Autowired
    private VentaCreditoGraphQL ventaCreditoGraphQL;
    @Autowired
    private CobroService cobroService;
    @Autowired
    private CambioService cambioService;
    @Autowired
    private DeliveryService deliveryService;
    @Autowired
    private CobroDetalleGraphQL cobroDetalleGraphQL;
    @Autowired
    private CobroDetalleService cobroDetalleService;
    @Autowired
    private MonedaService monedaService;
    @Autowired(required = false)
    private com.franco.dev.service.financiero.MonedaFacturaResolver monedaFacturaResolver;
    @Autowired
    private VentaDuplicadaCacheService ventaDuplicadaCacheService;
    @Autowired
    private SorteoParticipacionService sorteoParticipacionService;
    private Sucursal sucursal;

    public Optional<Venta> venta(Long id, Long sucId) {
        Optional<Venta> venta = service.findById(id);
        // Tambien las de delivery: cada cajero opera solo los suyos (Franco, 30/10).
        venta.ifPresent(v -> pdvCajaService.exigirAccesoARegistroDeCaja(v.getCaja()));
        return venta;
    }

    public List<Venta> ventas(int page, int size, Long sucId) {
        Pageable pageable = PageRequest.of(page, size);
        return service.findAll(pageable);
    }

    // public List<Venta> ventaSearch(String texto){
    // return service.findByAll(texto);
    // }

    @Transactional
    public Venta saveVenta2(VentaInput ventaInput) {
        auditorUsuarioId.verificar("VentaGraphQL.saveVenta2", ventaInput.getUsuarioId());
        ModelMapper m = new ModelMapper();
        Venta e = m.map(ventaInput, Venta.class);
        if (ventaInput.getUsuarioId() != null)
            e.setUsuario(usuarioService.findById(ventaInput.getUsuarioId()).orElse(null));
        if (ventaInput.getClienteId() != null) {
            e.setCliente(clienteService.findById(ventaInput.getClienteId()).orElse(null));
        } else {
            e.setCliente(clienteService.findById((long) 0).orElse(null));
        }
        if (ventaInput.getFormaPagoId() != null)
            e.setFormaPago(formaPagoService.findById(ventaInput.getFormaPagoId()).orElse(null));
        if (ventaInput.getCajaId() != null)
            e.setCaja(pdvCajaService.findById(ventaInput.getCajaId()).orElse(null));
        e.setSucursalId(Long.valueOf(env.getProperty("sucursalId")));
        // Delivery en la moneda del PDV (fase 4): la venta del delivery nace y se actualiza por aca.
        aplicarMonedaDeLaVenta(e, ventaInput, 0);
        return service.saveAndSend(e, false);
    }

    /** Estado guardado de la venta, solo si los avisos estan encendidos (sin costo con el flag apagado). */
    public VentaEstado estadoActual(Long ventaId) {
        if (ventaId == null || !eventoEmisor.encendido()) return null;
        return service.findById(ventaId).map(Venta::getEstado).orElse(null);
    }

    /** venta.concluida (fase 2, #246): en la TX de la operacion, solo al pasar a CONCLUIDA. */
    public void emitirConcluida(VentaEstado anterior, Venta venta, List<VentaItem> items) {
        emitirConcluida(anterior, venta, items, null);
    }

    /** guardados: los detalles del cobro que se acaban de guardar; null = se leen de la base. */
    public void emitirConcluida(VentaEstado anterior, Venta venta, List<VentaItem> items,
                                List<com.franco.dev.domain.operaciones.CobroDetalle> guardados) {
        if (!com.franco.dev.eventos.EventosVenta.concluyeAhora(anterior, venta)) return;
        java.util.function.Supplier<List<com.franco.dev.domain.operaciones.CobroDetalle>> detalles =
                () -> guardados != null ? guardados
                        : venta.getCobro() != null ? cobroDetalleService.findByCobroId(venta.getCobro().getId()) : java.util.Collections.emptyList();
        List<com.franco.dev.domain.operaciones.CobroDetalle>[] cache = new List[1];
        eventoEmisor.emitirProyeccion("venta.concluida", "baja",
                venta.getUsuario() != null ? venta.getUsuario().getId() : null,
                "venta/" + venta.getSucursalId() + "/" + venta.getId(),
                () -> {
                    cache[0] = detalles.get();
                    List<VentaItem> it = items != null ? items : ventaItemService.findByVentaId(venta.getId());
                    return com.franco.dev.eventos.EventosVenta.venta(venta, it, cache[0]);
                },
                () -> com.franco.dev.eventos.EventosVenta.atributosVenta(venta, cache[0] != null ? cache[0] : detalles.get()));
    }

    @Transactional
    public Venta saveVenta(VentaInput ventaInput, List<VentaItemInput> ventaItemList, CobroInput cobroInput,
            List<CobroDetalleInput> cobroDetalleList, Boolean ticket, Boolean facturar, String printerName,
            String local, Long pdvId, VentaCreditoInput ventaCreditoInput,
            List<VentaCreditoCuotaInput> ventaCreditoCuotaInputList, Boolean imprimirEnCliente,
            SorteoClienteInput sorteoCliente)
            throws Exception, GraphQLException {
        if (ventaItemList == null && cobroDetalleList == null && cobroDetalleList == null) {
            // Sin items es una edicion (delivery): conserva al cajero original. Solo si la venta existe:
            // un id inventado no puede esquivar la firma (issue #142).
            if (ventaInput.getId() != null && service.findById(ventaInput.getId()).isPresent()) {
                auditorUsuarioId.verificar("VentaGraphQL.saveVenta", ventaInput.getUsuarioId());
            } else {
                ventaInput.setUsuarioId(auditorUsuarioId.firmante("VentaGraphQL.saveVenta",
                        ventaInput.getUsuarioId(), ventaInput.getCajaId()));
            }
            return this.saveVenta2(ventaInput);
        }
        // Antes de la huella: la huella, la factura silenciosa y el sorteo leen ventaInput (issue #142).
        String op = "VentaGraphQL.saveVenta";
        ventaInput.setUsuarioId(auditorUsuarioId.firmante(op, ventaInput.getUsuarioId(), ventaInput.getCajaId()));
        if (cobroInput != null)
            cobroInput.setUsuarioId(auditorUsuarioId.firmanteSecundario(op, cobroInput.getUsuarioId(),
                    ventaInput.getCajaId()));
        if (ventaCreditoInput != null)
            ventaCreditoInput.setUsuarioId(auditorUsuarioId.firmanteSecundario(op,
                    ventaCreditoInput.getUsuarioId(), ventaInput.getCajaId()));
        // Antes de la huella y del primer write: un rechazo no deja nada a medias. Misma condicion que guarda el credito.
        if (ventaCreditoInput != null && ventaCreditoCuotaInputList != null)
            exigirConvenioSolo(ventaCreditoInput.getClienteId(), cobroDetalleList, Collections.emptyList());
        if (ventaItemList != null)
            precioReservadoValidador.exigir(
                    clienteHabilitante(ventaInput, ventaCreditoInput, ventaCreditoCuotaInputList),
                    ventaItemList.stream().map(VentaItemInput::getPrecioVentaId).collect(Collectors.toList()));

        // Se reserva la huella de la venta ANTES del primer write. Consultar y recien poblar el
        // cache despues de persistir dejaba pasar a dos requests concurrentes (caja 662).
        VentaDuplicadaCacheService.Reserva reservaVenta =
                ventaDuplicadaCacheService.reservar(ventaInput.getUsuarioId(), ventaItemList);
        if (reservaVenta.esDuplicado()) {
            Long ventaIdPrevia = reservaVenta.getVentaIdPrevia();
            throw new GraphQLException(ventaIdPrevia != null
                    ? String.format("Ya existe una venta similar creada recientemente (ID: %d). "
                            + "Debe esperar al menos 5 segundos entre ventas.", ventaIdPrevia)
                    : "Hay una venta identica en curso. Espere a que termine antes de reintentar.");
        }

        // Antes del primer write: la lectura corre fuera de esta transaccion y nunca lanza (issue #127).
        PoliticaFacturacion politicaFacturacion = configuracionFacturacionLector.resolver();

        Venta venta = null;
        Cobro cobro = null;
        List<VentaItem> ventaItemList1 = new ArrayList<>();
        // Para venta.concluida: sale solo en la transicion a CONCLUIDA (una venta que ya lo estaba no repite)
        VentaEstado estadoAnterior = estadoActual(ventaInput.getId());
        // El try/finally envuelve TODO el tramo reservado. No alcanza con cubrir el camino de
        // deshacerVenta: hay salidas por excepcion que ni siquiera llegan ahi, como el throw de
        // "Esta caja ya esta cerrada" mas abajo. Y el rollback de la transaccion no toca el cache.
        boolean reservaConfirmada = false;
        try {
            List<com.franco.dev.domain.operaciones.CobroDetalle> detallesGuardados = new java.util.ArrayList<>();
            cobro = cobroGraphQL.guardarCobro(cobroInput, cobroDetalleList, ventaInput.getCajaId(), detallesGuardados);
            if (cobro != null) {
                ModelMapper m = new ModelMapper();
                Venta e = m.map(ventaInput, Venta.class);
                if (e.getUsuario() != null)
                    e.setUsuario(usuarioService.findById(ventaInput.getUsuarioId()).orElse(null));
                if (e.getCliente() != null) {
                    e.setCliente(clienteService.findById(ventaInput.getClienteId()).orElse(null));
                } else {
                    e.setCliente(clienteService.findById((long) 0).orElse(null));
                }
                if (e.getFormaPago() != null)
                    e.setFormaPago(formaPagoService.findById(ventaInput.getFormaPagoId()).orElse(null));
                if (e.getCaja() != null)
                    e.setCaja(pdvCajaService.findById(ventaInput.getCajaId()).orElse(null));
                if (e.getCaja().getConteoCierre() != null)
                    throw new GraphQLException("Esta caja ya esta cerrada");
                e.setCobro(cobro);
                e.setSucursalId(Long.valueOf(env.getProperty("sucursalId")));
                aplicarMonedaDeLaVenta(e, ventaInput, ventaItemList != null ? ventaItemList.size() : 0);
                venta = service.saveAndSend(e, false);
                if (venta != null) {
                    ventaItemList1 = ventaItemGraphQL.saveVentaItemList(ventaItemList, venta.getId());
                    emitirConcluida(estadoAnterior, venta, ventaItemList1, detallesGuardados);
                
                    // La venta existe: la reserva pasa a ser el antecedente que bloquea a la gemela.
                    if (venta.getId() != null) {
                        ventaDuplicadaCacheService.confirmar(reservaVenta, venta.getId(), venta.getCreadoEn());
                        reservaConfirmada = true;
                    }

                    if (venta.getDelivery() != null && venta.getEstado() == VentaEstado.CONCLUIDA
                            && venta.getDelivery().getEstado() != DeliveryEstado.CONCLUIDO) {
                        venta.getDelivery().setEstado(DeliveryEstado.CONCLUIDO);
                        deliveryService.save(venta.getDelivery());
                    }
                }
            }
        } finally {
            if (!reservaConfirmada) {
                ventaDuplicadaCacheService.liberar(reservaVenta);
            }
        }
        if (venta.getId() == null) {
            deshacerVenta(venta, cobro, null);
        } else {
            boolean credito = ventaCreditoInput != null && ventaCreditoCuotaInputList != null;
            // Que comprobante lleva la venta lo decide la politica de facturacion, no el boton (issue #127).
            // Con la tabla vacia la decision es la de siempre: ver PoliticaFacturacionServiceTest.
            PoliticaFacturacionService.RutaVenta ruta = politicaFacturacionService.decidirRuta(ticket, facturar,
                    pdvId, credito, politicaFacturacion);
            // Impresion desde el cliente: la ruta es la misma, pero el comprobante se escribe en memoria
            // y vuelve en venta.ticketEscpos en vez de salir por la impresora del filial.
            ByteArrayOutputStream ticketCliente = Boolean.TRUE.equals(imprimirEnCliente)
                    ? new ByteArrayOutputStream() : null;
            try {
                switch (ruta) {
                    case FACTURA_E_IMPRESION:
                        facturarEImprimir(venta, cobro, ventaItemList1, cobroDetalleList, printerName, local,
                                pdvId, credito ? ventaCreditoInput : null,
                                credito ? ventaCreditoCuotaInputList : null, politicaFacturacion, ticketCliente);
                        break;
                    case PAGARE_CREDITO:
                        VentaCredito ventaCredito = guardarVentaCredito(venta, ventaCreditoInput,
                                ventaCreditoCuotaInputList);
                        if (ventaCredito != null) {
                            printTicket58mm(venta, cobro, ventaItemList1, cobroDetalleList, false, printerName, local,
                                    true, ventaCreditoCuotaInputList, null, ticketCliente);
                        }
                        break;
                    case TICKET_SIMPLE:
                        printTicket58mm(venta, cobro, ventaItemList1, cobroDetalleList, false, printerName, local,
                                false, null, null, ticketCliente);
                        break;
                    case SIN_FACTURA:
                        // Sin comprobante automatico: la politica no la factura, o el frontend ya
                        // emitio una factura manual (facturar=false) y no se duplica el fiscal.
                        break;
                    case FACTURA_SILENCIOSA: {
                        FacturaLegalInput facturaLegalInput = new FacturaLegalInput();
                        List<FacturaLegalItemInput> facturaLegalItemInputList = new ArrayList<>();
                        // Armar el input no escribe nada: si falla, el turno vuelve siempre y la
                        // proxima venta reintenta (como con el contador viejo, que quedaba en 0).
                        try {
                            facturaLegalItemInputList = itemsFacturaSilenciosa(ventaItemList1);
                            facturaLegalInput = inputFacturaSilenciosa(venta, facturaLegalItemInputList,
                                    ventaInput.getUsuarioId(), ventaCreditoInput != null,
                                    cobroDetalleService.ajusteDe(cobro, cobroDetalleList));
                            aplicarMonedaDeFactura(facturaLegalInput, venta);
                        } catch (RuntimeException armado) {
                            if (PoliticaFacturacionService.salioDeUnTurno(ruta, politicaFacturacion)) {
                                politicaFacturacionService.devolverTurno();
                            }
                            throw armado;
                        }

                        facturarEnSilencio(facturaLegalInput, facturaLegalItemInputList, printerName, pdvId,
                                politicaFacturacion);
                        break;
                    }
                }
                // Despues del comprobante y antes de armar el base64: en modo FRONTEND los tickets
                // del sorteo quedan al final del mismo stream. Nunca lanza.
                registrarEImprimirSorteo(venta, cobroDetalleList, sorteoCliente, ventaInput.getUsuarioId(),
                        printerName, local, ticketCliente);
                if (ticketCliente != null && ticketCliente.size() > 0) {
                    venta.setTicketEscpos(Base64.getEncoder().encodeToString(ticketCliente.toByteArray()));
                }

            } catch (VentaNoFacturableException rechazo) {
                // La venta no se guarda (saveVenta revierte al salir la excepcion) y el cajero va a
                // reintentar enseguida: se suelta la huella para que no lo frene el control de
                // ventas duplicadas, que no se entera del rollback.
                ventaDuplicadaCacheService.liberar(reservaVenta);
                throw rechazo;
            } catch (Exception e) {
                e.printStackTrace();
                // El comprobante fallo pero la venta se confirma igual: el cliente ya dio sus datos,
                // asi que la participacion se registra igual (se puede reimprimir). La impresion aca
                // es best-effort: en modo FRONTEND los bytes no vuelven al desktop.
                registrarEImprimirSorteo(venta, cobroDetalleList, sorteoCliente, ventaInput.getUsuarioId(),
                        printerName, local, ticketCliente);
                return venta;
            }
        }
        return venta;
    }

    /** Factura silenciosa en otra moneda (modulo FACTURACION, o la de la venta). Sin eso, como siempre. */
    void aplicarMonedaDeFactura(FacturaLegalInput input, Venta venta) {
        if (monedaFacturaResolver == null || input == null) return;
        monedaFacturaResolver.para(venta).ifPresent(mf -> {
            input.setMonedaExtranjera(mf.getCodigoIso());
            input.setTipoCambio(mf.getTipoCambio());
        });
    }

    /**
     * La venta en la moneda del PDV (V111.5): moneda, cotizacion y total en esa moneda, tal como los
     * manda el escritorio. total_gs sigue siendo el equivalente en la moneda de la empresa. Sin
     * monedaId, o con la moneda de la empresa, la venta queda como siempre (columnas en NULL). Si el
     * equivalente no da con total_moneda x cotizacion queda VENTA_MONEDA_DISTINTA en el log; no se
     * rechaza, igual que el rastro del precio.
     */
    void aplicarMonedaDeLaVenta(Venta e, VentaInput input, int items) {
        e.setMoneda(null);
        e.setCotizacion(null);
        e.setTotalMoneda(null);
        if (input == null || input.getMonedaId() == null) return;
        Moneda empresa = monedaService.principal();
        Moneda moneda = monedaService.findById(input.getMonedaId()).orElse(null);
        if (!MonedaVenta.esOtraMoneda(moneda, empresa)) return;
        e.setMoneda(moneda);
        e.setCotizacion(MonedaVenta.aBigDecimal(input.getCotizacion()));
        e.setTotalMoneda(MonedaVenta.aBigDecimal(input.getTotalMoneda()));
        int decimales = MonedaVenta.decimales(empresa);
        BigDecimal calculado = MonedaVenta.equivalente(e.getTotalMoneda(), e.getCotizacion(), decimales);
        if (calculado == null || !MonedaVenta.coincide(input.getTotalGs(), calculado, decimales, Math.max(items, 1))) {
            log.warn("VENTA_MONEDA_DISTINTA usuario={} moneda={} totalMoneda={} cotizacion={} totalGs={} calculado={}",
                    input.getUsuarioId(), moneda.getId(), input.getTotalMoneda(), input.getCotizacion(),
                    input.getTotalGs(), calculado);
        }
    }

    /**
     * Registra la participacion del cliente en los sorteos que califican (con el total real de la
     * venta) e imprime sus tickets: por la impresora del filial, o al final de {@code ticketCliente}
     * en modo FRONTEND. En las rutas sin comprobante los tickets salen solos.
     * <p>
     * <b>Nunca lanza:</b> el registro corre en transacciones propias (ver
     * {@link SorteoParticipacionService}) y cualquier error se loguea; la venta se guarda igual.
     * Sin {@code sorteoCliente} (no participa, o desktop viejo) no hace nada.
     */
    void registrarEImprimirSorteo(Venta venta, List<CobroDetalleInput> cobroDetalleList,
            SorteoClienteInput sorteoCliente, Long usuarioId, String printerName, String local,
            OutputStream ticketCliente) {
        if (sorteoCliente == null || venta == null || sorteoParticipacionService == null) return;
        if (ventaVaARevertirse()) {
            log.warn("Venta {}: la transaccion ya esta marcada para revertir; no se registra el sorteo", venta.getId());
            return;
        }
        try {
            List<SorteoParticipacionService.Participacion> participaciones =
                    sorteoParticipacionService.registrar(venta, cobroDetalleList, sorteoCliente, usuarioId);
            if (participaciones == null || participaciones.isEmpty()) return;
            Boolean impreso = impresionService.printSorteoTickets(
                    SorteoParticipacionService.tickets(participaciones, false), printerName, local, ticketCliente);
            if (!Boolean.TRUE.equals(impreso)) {
                log.warn("Venta {}: la participacion en sorteos quedo registrada pero los tickets no se imprimieron; "
                        + "se pueden reimprimir", venta.getId());
            }
            venta.setSorteoTickets(SorteoParticipacionService.resumen(participaciones));
        } catch (Exception e) {
            log.error("Venta {}: fallo el sorteo; la venta sigue igual: {}", venta.getId(), e.getMessage(), e);
        }
    }

    /**
     * True si la transaccion de la venta ya quedo rollback-only: registrar o imprimir tickets seria
     * de una venta que no se va a confirmar. Sin transaccion (tests) devuelve false.
     */
    boolean ventaVaARevertirse() {
        try {
            return TransactionAspectSupport.currentTransactionStatus().isRollbackOnly();
        } catch (Exception sinTransaccion) {
            return false;
        }
    }

    /**
     * Items de la factura silenciosa al precio que cobro el PDV ({@code venta_item.precio}), igual que
     * {@code FacturaService.crearFacturaLegalDesdeVenta}. El precio de lista puede no ser el cobrado.
     */
    static List<FacturaLegalItemInput> itemsFacturaSilenciosa(List<VentaItem> ventaItems) {
        List<FacturaLegalItemInput> items = new ArrayList<>();
        for (VentaItem vi : ventaItems) {
            FacturaLegalItemInput fiInput = new FacturaLegalItemInput();
            fiInput.setVentaItemId(vi.getId());
            fiInput.setPresentacionId(vi.getPresentacion().getId());
            fiInput.setIva(vi.getPresentacion().getProducto().getIva());
            fiInput.setDescripcion(vi.getPresentacion().getProducto().getDescripcionFactura());
            fiInput.setCantidad(vi.getCantidad());
            Double precio = vi.getPrecio() != null ? vi.getPrecio()
                    : vi.getPrecioVenta().getPrecio() - (vi.getValorDescuento() != null ? vi.getValorDescuento() : 0.0);
            fiInput.setPrecioUnitario(precio);
            fiInput.setTotal(fiInput.getCantidad() * fiInput.getPrecioUnitario());
            items.add(fiInput);
        }
        return items;
    }

    /**
     * Cabecera de la factura silenciosa con el descuento del cobro: el builder lo distribuye en los
     * parciales y SIFEN lo prorratea por item. El aumento no entra, porque SIFEN no prorratea un
     * descuento negativo y la factura y el DE quedarian con totales distintos.
     *
     * @throws GraphQLException si el descuento cubre el total. SIFEN lo rechazaria con una excepcion
     *                          dentro de la transaccion de la venta, que la deja rollback-only y
     *                          pierde la venta ya cobrada. Aca todavia no se escribio nada: el
     *                          turno vuelve y la venta se guarda sin factura.
     */
    static FacturaLegalInput inputFacturaSilenciosa(Venta venta, List<FacturaLegalItemInput> items,
                                                    Long usuarioId, boolean credito, AjusteCobro ajuste) {
        FacturaLegalInput facturaLegalInput = new FacturaLegalInput();
        if (venta.getCliente() == null) {
            facturaLegalInput.setNombre("SIN NOMBRE");
            facturaLegalInput.setRuc("X");
        } else {
            facturaLegalInput.setNombre(venta.getCliente().getPersona().getNombre());
            facturaLegalInput.setRuc(venta.getCliente().getPersona().getDocumento());
        }
        facturaLegalInput.setVentaId(venta.getId());
        facturaLegalInput.setCredito(credito);
        facturaLegalInput.setUsuarioId(usuarioId);

        double bruto = 0.0;
        for (FacturaLegalItemInput fi : items) {
            bruto += fi.getTotal() != null ? fi.getTotal() : 0.0;
        }
        double descuento = Math.max(ajuste.getNeto(), 0.0);
        if (descuento > 0 && descuento >= bruto) {
            throw new GraphQLException(String.format(
                    "El descuento (%.0f) cubre el total de la venta %d (%.0f): no se emite la factura",
                    descuento, venta.getId(), bruto));
        }
        facturaLegalInput.setDescuento(descuento);
        facturaLegalInput.setTotalFinal(bruto - descuento);
        return facturaLegalInput;
    }

    /**
     * Factura silenciosa: genera la factura legal con su DE, sin imprimir. Si falla no rompe la
     * venta, salvo que el cajero pueda corregirlo ({@link VentaNoFacturableException}): ahi la
     * venta se rechaza con el motivo (issue #170).
     */
    void facturarEnSilencio(FacturaLegalInput facturaLegalInput, List<FacturaLegalItemInput> items,
            String printerName, Long pdvId, PoliticaFacturacion politica) {
        PoliticaFacturacionService.RutaVenta ruta = PoliticaFacturacionService.RutaVenta.FACTURA_SILENCIOSA;
        try {
            facturaLegalGraphQL.saveFacturaLegal(facturaLegalInput, items, printerName, pdvId.intValue(), false);
        } catch (Exception fe) {
            log.error("❌ Error en facturación silenciosa: {}", fe.getMessage(), fe);
            devolverTurnoSiCorresponde(ruta, politica, fe);
            VentaNoFacturableException rechazo = VentaNoFacturableException.en(fe);
            if (rechazo != null) {
                throw rechazo;
            }
        }
    }

    /**
     * "Venta + Ticket": factura la venta e imprime el ticket-factura. Se llama desde
     * {@link #saveVenta}, dentro de su transaccion y sin pasar por el proxy.
     * <p>
     * {@code FacturaService} devuelve null cuando una validacion corto antes de escribir (timbrado
     * vencido, rango agotado, timbrado sin telefono): la venta sigue viva y no hay factura. Ahi sale
     * el ticket simple, para que el cliente no se vaya sin comprobante, y el turno vuelve. Cualquier
     * otra falla llega como excepcion, con la venta ya rollback-only: ni papel ni turno (issue #169).
     * <p>
     * Venta a credito ({@code ventaCreditoInput} y sus cuotas, los dos o ninguno): antes de facturar
     * se guarda el VentaCredito, que esta ruta no guardaba (issue #133), y con la factura ya
     * creada sale el pagare en un papel aparte, antes del ticket-factura. Sin factura, el respaldo
     * es el ticket con pagare.
     */
    void facturarEImprimir(Venta venta, Cobro cobro, List<VentaItem> ventaItemList,
            List<CobroDetalleInput> cobroDetalleList, String printerName, String local, Long pdvId,
            VentaCreditoInput ventaCreditoInput, List<VentaCreditoCuotaInput> ventaCreditoCuotaInputList,
            PoliticaFacturacion politica, OutputStream ticketCliente) throws Exception {
        PoliticaFacturacionService.RutaVenta ruta = PoliticaFacturacionService.RutaVenta.FACTURA_E_IMPRESION;
        // Solo hay pagare si el credito quedo guardado, como en PAGARE_CREDITO.
        List<VentaCreditoCuotaInput> cuotasPagare = null;
        if (ventaCreditoInput != null && ventaCreditoCuotaInputList != null) {
            try {
                if (guardarVentaCredito(venta, ventaCreditoInput, ventaCreditoCuotaInputList) != null) {
                    cuotasPagare = ventaCreditoCuotaInputList;
                }
            } catch (RuntimeException ce) {
                // La venta se pierde sin haber intentado facturar: el turno que tomo vuelve.
                if (PoliticaFacturacionService.salioDeUnTurno(ruta, politica)) {
                    politicaFacturacionService.devolverTurno();
                }
                throw ce;
            }
        }
        FacturaLegal facturaLegalConDE;
        try {
            // Crear factura legal con documento electrónico integrado (incluye cálculo de descuentos)
            facturaLegalConDE = facturaService.crearFacturaLegalDesdeVenta(venta, ventaItemList, pdvId, cobroDetalleList);
        } catch (Exception fe) {
            devolverTurnoSiCorresponde(ruta, politica, fe);
            throw fe;
        }
        if (facturaLegalConDE == null) {
            log.warn("La venta {} sale sin ticket-factura: no se pudo crear su factura", venta.getId());
            if (PoliticaFacturacionService.salioDeUnTurno(ruta, politica)) {
                politicaFacturacionService.devolverTurno();
            }
            printTicket58mm(venta, cobro, ventaItemList, cobroDetalleList, false, printerName, local,
                    cuotasPagare != null, cuotasPagare, null, ticketCliente);
            return;
        }
        if (cuotasPagare != null) {
            // Si el pagare falla no se relanza: la venta, el credito y la factura ya estan, y
            // relanzar dejaria al cliente tambien sin el ticket-factura.
            try {
                imprimirPagareSuelto(venta, printerName, local, cuotasPagare, ticketCliente);
            } catch (Exception e) {
                log.error("La venta {} se facturo pero no se pudo imprimir su pagare: {}", venta.getId(),
                        e.getMessage(), e);
            }
        }
        try {
            // Imprimir el ticket/factura con los datos del DE (en su moneda si es otra que la de la empresa)
            facturaLegalGraphQL.imprimirTicketFactura(venta, facturaLegalConDE, null, printerName, ticketCliente);
        } catch (Exception fe) {
            devolverTurnoSiCorresponde(ruta, politica, fe);
            throw fe;
        }
    }

    /** Cuanto se espera a que el pagare quede enviado a la impresora antes de seguir con la factura. */
    private static final long ESPERA_ENVIO_PAGARE_MS = 5000;

    /**
     * Los pagares de una venta a credito ya facturada, en un papel aparte: el cliente se lleva el
     * ticket-factura y la caja se queda con el pagare firmado. Lleva solo los pagares, sin repetir
     * la venta. Se arma entero antes de mandarlo, para no dejar un pagare a medias.
     * <p>
     * Sale ANTES que el ticket-factura y termina con un corte. En la impresora del filial se espera
     * a que el trabajo quede enviado: el envio corre en otro hilo y, sin esperar, el ticket-factura
     * (que no corta el papel) podia llegar a la cola en cualquier orden. Con {@code destino != null}
     * se escribe ahi (impresion desde el cliente) y el ticket-factura va a continuacion.
     */
    void imprimirPagareSuelto(Venta venta, String printerName, String local,
            List<VentaCreditoCuotaInput> cuotas, OutputStream destino) throws Exception {
        if (cuotas.isEmpty()) {
            return;
        }
        PrintService impresora = destino == null ? printingService.getPrintService(printerName) : null;
        if (destino == null && impresora == null) {
            log.warn("La venta {} queda sin pagare impreso: no se encontro la impresora {}", venta.getId(),
                    printerName);
            return;
        }
        ByteArrayOutputStream papel = new ByteArrayOutputStream();
        EscPos escpos = new EscPos(papel);
        Style center = new Style().setJustification(EscPosConst.Justification.Center);
        escpos.writeLF("--------------------------------");
        PagareTicket.escribir(escpos, center, venta, sucursalService.sucursalActual(), local, cuotas);
        escpos.feed(5);
        escpos.cut(EscPos.CutMode.FULL);

        if (destino != null) {
            papel.writeTo(destino);
            return;
        }
        PrinterOutputStream salida = new PrinterOutputStream(impresora);
        try {
            papel.writeTo(salida);
        } finally {
            salida.closeYEsperarEnvio(ESPERA_ENVIO_PAGARE_MS);
        }
    }

    /** Guarda el VentaCredito de la venta con sus cuotas, dentro de la transaccion de {@link #saveVenta}. */
    private VentaCredito guardarVentaCredito(Venta venta, VentaCreditoInput ventaCreditoInput,
            List<VentaCreditoCuotaInput> ventaCreditoCuotaInputList) {
        ventaCreditoInput.setVentaId(venta.getId());
        ventaCreditoInput.setSucursalId(venta.getSucursalId());
        return ventaCreditoGraphQL.saveVentaCredito(ventaCreditoInput, ventaCreditoCuotaInputList);
    }

    /**
     * Si la factura de esta venta salio de un turno del contador y fallo en una validacion previa a
     * escribir, el turno vuelve y la proxima venta lo intenta. Una falla posterior (o sistematica:
     * SIFEN caido, error despues del insert) no lo devuelve: reintentarla en cada venta, dentro de
     * su transaccion, multiplicaria las ventas perdidas.
     */
    private void devolverTurnoSiCorresponde(PoliticaFacturacionService.RutaVenta ruta,
                                            PoliticaFacturacion politica, Exception error) {
        if (PoliticaFacturacionService.salioDeUnTurno(ruta, politica)
                && PoliticaFacturacionService.fallaAntesDeEscribir(error)) {
            politicaFacturacionService.devolverTurno();
        }
    }

    public Boolean imprimirPagare(Long ventaId, List<VentaCreditoCuotaInput> itens, String printerName, String local,
            Long sucId) {
        rolSesionService.exigirAdmin();
        Venta venta = service.findById(ventaId).orElse(null);
        try {
            if (venta != null) {
                Cobro cobro = cobroGraphQL.cobro(venta.getCobro().getId(), venta.getSucursalId()).orElse(null);
                List<VentaItem> ventaItemList = ventaItemGraphQL.ventaItemListPorVentaId(venta.getId(),
                        venta.getSucursalId());
                if (cobro != null) {
                    List<CobroDetalleInput> cobroDetalleList = new ArrayList<>();
                    printTicket58mm(venta, cobro, ventaItemList, cobroDetalleList, true, printerName, local, true,
                            itens, null);
                    return true;
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        return false;
    }

    public Boolean deleteVenta(Long id, Long sucId) {
        return service.deleteById(id);
    }

    public Long countVenta() {
        return service.count();
    }

    public void deshacerVenta(Venta venta, Cobro cobro, Long sucId) {
        if (cobro != null) {
            cobroGraphQL.deleteCobro(cobro.getId(), null);
        }
    }

    // public void printTest(String printerName) {
    // System.out.println("imprimiendo en la impresora " + printerName);
    // PrintService selectedPrintService = null;
    // File file = null;
    // JRBeanCollectionDataSource dataSource = new JRBeanCollectionDataSource(null);
    // Map<String, Object> parameters = new HashMap<>();
    // parameters.put("nombre", "Gabriel");
    // try {
    // System.out.println(imageService.storageDirectoryPathReports+"ticket58.jrxml");
    // file =
    // ResourceUtils.getFile(imageService.storageDirectoryPathReports+"ticket58.jrxml");
    // System.out.println("file es: " + file.getAbsolutePath());
    // } catch (FileNotFoundException e) {
    // e.printStackTrace();
    // }
    // JasperReport jasperReport = null;
    // JasperPrint jasperPrint1 = null;
    // try {
    // System.out.println("Creando el reporte");
    // jasperReport = JasperCompileManager.compileReport(file.getAbsolutePath());
    // jasperPrint1 = JasperFillManager.fillReport(jasperReport, parameters, new
    // JREmptyDataSource());
    // System.out.println("reporte creado, cant de paginas: " +
    // jasperPrint1.getPages().size());
    // } catch (JRException e) {
    // e.printStackTrace();
    // }
    // JRPrintServiceExporter exporter = new JRPrintServiceExporter();
    // SimplePrintServiceExporterConfiguration configuration = new
    // SimplePrintServiceExporterConfiguration();
    // configuration.setDisplayPageDialog(false);
    // configuration.setDisplayPrintDialog(false);
    //
    // exporter.setExporterInput(new SimpleExporterInput(jasperPrint1));
    // exporter.setConfiguration(configuration);
    //
    // PrintService[] printServices = PrintServiceLookup.lookupPrintServices(null,
    // null);
    // System.out.println("Number of print services: " + printServices.length);
    // for (PrintService printer : printServices) {
    // System.out.println("Printer: " + printer.getName());
    // if (printer.getName().contains(printerName)) {
    // System.out.println("impresora seleccionada: " + printer.getName());
    // selectedPrintService = printer;
    // }
    // }
    //
    // if (selectedPrintService != null) {
    // System.out.println("impresora encontrada, imprimiendo");
    // try {
    // System.out.println("exportando con exporter");
    // exporter.exportReport();
    // System.out.println("exporter " + exporter.getPrintStatus());
    //// exporter.
    // } catch (JRException e) {
    // e.printStackTrace();
    // }
    // } else {
    // System.out.println("You did not set the printer!");
    // }
    //
    // }

    public Boolean printTicket58mm(Venta venta, Cobro cobro, List<VentaItem> ventaItemList,
            List<CobroDetalleInput> cobroDetalleList, Boolean reimpresion, String printerName, String local,
            Boolean pagare, List<VentaCreditoCuotaInput> itens, Delivery delivery) throws Exception {
        return printTicket58mm(venta, cobro, ventaItemList, cobroDetalleList, reimpresion, printerName, local,
                pagare, itens, delivery, null);
    }

    /**
     * Con {@code destino != null} el ticket se escribe ahi y NO se busca impresora: es la impresion
     * desde el cliente (el desktop recibe los bytes y los imprime en su impresora local). Con
     * {@code destino == null} hace exactamente lo de siempre.
     */
    public Boolean printTicket58mm(Venta venta, Cobro cobro, List<VentaItem> ventaItemList,
            List<CobroDetalleInput> cobroDetalleList, Boolean reimpresion, String printerName, String local,
            Boolean pagare, List<VentaCreditoCuotaInput> itens, Delivery delivery, OutputStream destino)
            throws Exception {
        return printTicket58mm(venta, cobro, ventaItemList, cobroDetalleList, reimpresion, printerName, local,
                pagare, itens, delivery, destino, false);
    }

    /**
     * Con {@code esperarEnvio} el cierre espera a que CUPS tome el trabajo y devuelve {@code false} si no
     * salio (reimpresion). Sin el, cierra como siempre: la venta imprime dentro de su transaccion (#213).
     */
    public Boolean printTicket58mm(Venta venta, Cobro cobro, List<VentaItem> ventaItemList,
            List<CobroDetalleInput> cobroDetalleList, Boolean reimpresion, String printerName, String local,
            Boolean pagare, List<VentaCreditoCuotaInput> itens, Delivery delivery, OutputStream destino,
            boolean esperarEnvio) throws Exception {
        Boolean ok = null;
        PrintService selectedPrintService = destino == null ? printingService.getPrintService(printerName) : null;

        if (sucursal == null) {
            sucursal = sucursalService.sucursalActual();
        }

        Double vueltoGs = 0.0;
        Double vueltoRs = 0.0;
        Double vueltoDs = 0.0;
        Double pagadoGs = 0.0;
        Double pagadoRs = 0.0;
        Double pagadoDs = 0.0;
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
            // En una venta en otra moneda, el envio que cobro el PDV y no la tarifa (#254): cuadran los totales.
            precioDeliveryGs = MonedaVenta.envioCobrado(delivery.getPrecio().getValor(), venta, MonedaVenta.decimales(monedaGs));
            precioDeliveryRs = precioDeliveryGs / cambioRs;
            precioDeliveryDs = precioDeliveryGs / cambioDs;
        }

        // El descuento sale del cobro guardado: reimprimir, el pagare y el delivery no traen el input
        // del PDV, y con el input solo esos tickets salian con "Desc. 0" y el total bruto.
        AjusteCobro ajuste = cobroDetalleService.ajusteDe(cobro != null ? cobro : venta.getCobro(),
                cobroDetalleList);
        // Descuento menos aumento, en la columna del medio de los totales: el aumento (cobrar de mas con
        // F8) suma al Final, que asi cierra con el pago. |aumento| porque hay aumentos guardados en
        // negativo (deliverys hasta 2024-10); redondeado porque uno en Rs/Us da Gs con decimales y el
        // intValue() de abajo lo truncaria (799 en vez de 800).
        Double ajusteNeto = ajuste.getDescuento() - Math.round(Math.abs(ajuste.getAumento()));

        if (cobroDetalleList != null) {
            for (CobroDetalleInput cdi : cobroDetalleList) {
                if (cdi.getVuelto() != null) {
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
        }

        if (destino != null || selectedPrintService != null) {
            OutputStream salida = destino != null ? destino
                    : salidaA(selectedPrintService, esperarEnvio);
            // creating the EscPosImage, need buffered image and algorithm.
            DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
            // Styles
            Style center = new Style().setJustification(EscPosConst.Justification.Center);
            Style factura = new Style().setJustification(EscPosConst.Justification.Center)
                    .setFontSize(Style.FontSize._1, Style.FontSize._1);
            QRCode qrCode = new QRCode();

            BufferedImage imageBufferedImage = ImageIO.read(new File(imageService.storageDirectoryPath + "logo.png"));
            imageBufferedImage = resize(imageBufferedImage, 200, 100);
            BitImageWrapper imageWrapper = new BitImageWrapper();
            EscPos escpos = null;
            escpos = new EscPos(salida);
            // escpos.setPrinterCharacterTable(EscPos.CharacterCodeTable.WPC1252.value);
            // escpos.setCharsetName("UTF-8");
            Bitonal algorithm = new BitonalThreshold();
            EscPosImage escposImage = new EscPosImage(new CoffeeImageImpl(imageBufferedImage), algorithm);
            imageWrapper.setJustification(EscPosConst.Justification.Center);
            escpos.writeLF("--------------------------------");
            escpos.write(imageWrapper, escposImage);
            escpos.writeLF(factura, "FRANCO AREVALOS S.A.");
            if (reimpresion == true) {
                escpos.writeLF(center.setBold(true), "REIMPRESION");
            }
            if (sucursal != null) {
                escpos.writeLF(center, "Suc: " + sucursal.getNombre());
                if (sucursal.getCiudad() != null) {
                    escpos.writeLF(center, sucursal.getCiudad().getDescripcion());
                }
            }
            if (local != null) {
                escpos.writeLF(center, "Local: " + local);
            }
            if (delivery != null) {
                escpos.writeLF("--------------------------------");
                escpos.writeLF(center, "Modo: Delivery");
                if (delivery.getTelefono() != null)
                    escpos.writeLF("Telefono: " + delivery.getTelefono());
                if (delivery.getDireccion() != null)
                    escpos.writeLF("Direccion: " + delivery.getDireccion());
                escpos.writeLF("--------------------------------");
            }
            escpos.writeLF(center.setBold(true), "Venta: " + venta.getId());

            if (venta.getUsuario().getPersona().getNombre().length() > 23) {
                escpos.writeLF("Cajero: " + removeAccents(venta.getUsuario().getPersona().getNombre()));
            } else {
                escpos.writeLF("Cajero: " + removeAccents(venta.getUsuario().getPersona().getNombre()));
            }

            escpos.writeLF("Fecha: " + venta.getCreadoEn().format(formatter));
            boolean enOtraMoneda = TicketMonedaVenta.aplica(venta);
            if (enOtraMoneda) {
                escpos.writeLF(TicketMonedaVenta.lineaMoneda(venta));
            }
            escpos.writeLF("--------------------------------");
            escpos.writeLF("Producto");
            escpos.writeLF("Cant  IVA   P.U              P.T");
            escpos.writeLF("--------------------------------");
            if (ventaItemList == null) {
                ventaItemList = ventaItemService.findByVentaId(venta.getId());
            }
            // Una sola consulta para todos los items: dentro del cobro, una por item serian N.
            Map<Long, List<String>> lineasLote = loteTicketService.lineasDeVentaItems(ventaItemList);
            for (VentaItem vi : ventaItemList) {
                String cantidad = df.format(vi.getCantidad().doubleValue()) + " ("
                        + vi.getPresentacion().getCantidad().intValue() + ") " + "10%";
                escpos.writeLF(vi.getProducto().getDescripcion());
                escpos.write(new Style().setBold(true), cantidad);
                String valorUnitario;
                String valorTotal;
                if (enOtraMoneda) {
                    // Venta en otra moneda: el cliente ve el precio en la moneda en que pago.
                    valorUnitario = TicketMonedaVenta.formato(TicketMonedaVenta.unitario(vi, venta), TicketMonedaVenta.decimales(venta));
                    valorTotal = TicketMonedaVenta.formato(TicketMonedaVenta.totalItem(vi, venta), TicketMonedaVenta.decimales(venta));
                } else {
                    valorUnitario = df
                            .format(PrecioCobrado.de(vi).intValue() - vi.getValorDescuento().intValue());
                    valorTotal = String.valueOf(
                            df.format((PrecioCobrado.de(vi).intValue() - vi.getValorDescuento().intValue())
                                    * vi.getCantidad().doubleValue()));
                }
                for (int i = 14; i > cantidad.length(); i--) {
                    escpos.write(" ");
                }
                escpos.write(valorUnitario);
                for (int i = 18 - valorUnitario.length(); i > valorTotal.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorTotal);
                loteTicketService.escribir(escpos, lineasLote.get(vi.getId()));
            }
            if (delivery != null) {
                escpos.writeLF("--------------------------------");
                escpos.write("Delivery: ");
                String deliveryGs = enOtraMoneda
                        ? TicketMonedaVenta.envio(venta, delivery.getPrecio().getValor())
                        : df.format(precioDeliveryGs.intValue());
                for (int i = 22; i > deliveryGs.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(deliveryGs);
            }
            // escpos.writeLF("--------------------------------");
            
            // Sección de descuentos y totales comentada - ahora se muestra por moneda abajo
            // if (descuento > 0) {
            //     escpos.write("Descuento Gs: ");
            //     String valorDescuentoGs = df.format(descuento.intValue());
            //     for (int i = 18; i > valorDescuentoGs.length(); i--) {
            //         escpos.write(" ");
            //     }
            //     escpos.writeLF(valorDescuentoGs);
            //     escpos.write("Descuento Rs: ");
            //     String valorDescuentoRs = String.format("%.2f", descuentoRs);
            //     for (int i = 18; i > valorDescuentoRs.length(); i--) {
            //         escpos.write(" ");
            //     }
            //     escpos.writeLF(valorDescuentoRs);
            //     escpos.write("Descuento Ds: ");
            //     String valorDescuentoDs = String.format("%.2f", descuentoDs);
            //     for (int i = 18; i > valorDescuentoDs.length(); i--) {
            //         escpos.write(" ");
            //     }
            //     escpos.writeLF(valorDescuentoDs);
            //     escpos.writeLF("--------------------------------");
            // }
            // escpos.write("Total Gs: ");
            // String valorGs = df
            //         .format(venta.getTotalGs().intValue() + precioDeliveryGs.intValue() - descuento.intValue());
            // for (int i = 22; i > valorGs.length(); i--) {
            //     escpos.write(" ");
            // }
            // escpos.writeLF(valorGs);
            // escpos.write("Total Rs: ");
            // String valorRs = String.format("%.2f", venta.getTotalRs() + precioDeliveryRs - descuentoRs);
            // for (int i = 22; i > valorGs.length(); i--) {
            //     escpos.write(" ");
            // }
            // escpos.writeLF(valorRs);
            // escpos.write("Total Ds: ");
            // String valorDs = String.format("%.2f", venta.getTotalDs() + precioDeliveryDs - descuentoDs);
            // for (int i = 22; i > valorGs.length(); i--) {
            //     escpos.write(" ");
            // }
            // escpos.writeLF(valorDs);
            // escpos.writeLF("--------------------------------");
            
            // Nueva sección de totales por moneda
            escpos.writeLF("------------Totales-------------");
            // Header: 4 (moneda) + 9 (Parcial) + 9 (Desc.) + 10 (Final) = 32
            escpos.write("   "); // 3 espacios para moneda
            escpos.write("   Parcial"); // 10 chars
            escpos.write("    "); // 4 espacios
            escpos.write(ajusteNeto < 0 ? " Aum." : "Desc."); // 5 chars
            escpos.write("     "); // 5 espacios
            escpos.writeLF("Final"); // 5 chars
            
            // Calcular totales por moneda
            Double totalParcialGs = venta.getTotalGs() + precioDeliveryGs;
            Double totalFinalGs = totalParcialGs - ajusteNeto;
            Double totalParcialRs = totalParcialGs / cambioRs;
            Double totalParcialDs = totalParcialGs / cambioDs;
            
            // Sin signo: el encabezado ya dice si es descuento o aumento
            Double ajusteGs = Math.abs(ajusteNeto);
            Double descuentoRsCalc = ajusteGs / cambioRs;
            Double descuentoDsCalc = ajusteGs / cambioDs;
            
            Double totalFinalRs = totalFinalGs / cambioRs;
            Double totalFinalDs = totalFinalGs / cambioDs;
            
            // Línea de Guaraníes
            escpos.write(monedaGs != null ? monedaGs.getAbreviatura() + ". " : "Gs. ");
            String parcialGsStr = NumberFormat.getNumberInstance(GERMAN).format(totalParcialGs.intValue());
            int espaciosParcialGs = 9 - parcialGsStr.length();
            for (int i = 0; i < espaciosParcialGs; i++) {
                escpos.write(" ");
            }
            escpos.write(parcialGsStr);
            
            String descGsStr = NumberFormat.getNumberInstance(GERMAN).format(ajusteGs.intValue());
            int espaciosDescGs = 9 - descGsStr.length();
            for (int i = 0; i < espaciosDescGs; i++) {
                escpos.write(" ");
            }
            escpos.write(descGsStr);
            
            String finalGsStr = NumberFormat.getNumberInstance(GERMAN).format(totalFinalGs.intValue());
            int espaciosFinalGs = 10 - finalGsStr.length();
            for (int i = 0; i < espaciosFinalGs; i++) {
                escpos.write(" ");
            }
            escpos.writeLF(finalGsStr);
            
            // Línea de Reales
            escpos.write(monedaRs != null ? monedaRs.getAbreviatura() + ". " : "Rs. ");
            String parcialRsStr = String.format(GERMAN, "%.2f", totalParcialRs);
            int espaciosParcialRs = 9 - parcialRsStr.length();
            for (int i = 0; i < espaciosParcialRs; i++) {
                escpos.write(" ");
            }
            escpos.write(parcialRsStr);
            
            String descRsStr = String.format(GERMAN, "%.2f", descuentoRsCalc);
            int espaciosDescRs = 9 - descRsStr.length();
            for (int i = 0; i < espaciosDescRs; i++) {
                escpos.write(" ");
            }
            escpos.write(descRsStr);
            
            String finalRsStr = String.format(GERMAN, "%.2f", totalFinalRs);
            int espaciosFinalRs = 10 - finalRsStr.length();
            for (int i = 0; i < espaciosFinalRs; i++) {
                escpos.write(" ");
            }
            escpos.writeLF(finalRsStr);
            
            // Línea de Dólares
            escpos.write(monedaDs != null ? monedaDs.getAbreviatura() + ". " : "Us. ");
            String parcialDsStr = String.format(GERMAN, "%.2f", totalParcialDs);
            int espaciosParcialDs = 9 - parcialDsStr.length();
            for (int i = 0; i < espaciosParcialDs; i++) {
                escpos.write(" ");
            }
            escpos.write(parcialDsStr);
            
            String descDsStr = String.format(GERMAN, "%.2f", descuentoDsCalc);
            int espaciosDescDs = 9 - descDsStr.length();
            for (int i = 0; i < espaciosDescDs; i++) {
                escpos.write(" ");
            }
            escpos.write(descDsStr);
            
            String finalDsStr = String.format(GERMAN, "%.2f", totalFinalDs);
            int espaciosFinalDs = 10 - finalDsStr.length();
            for (int i = 0; i < espaciosFinalDs; i++) {
                escpos.write(" ");
            }
            escpos.writeLF(finalDsStr);

            if (enOtraMoneda) {
                // El total exacto en la moneda de la venta (las lineas de arriba usan la cotizacion de hoy).
                escpos.writeLF(new Style().setBold(true), "Total " + venta.getMoneda().getDenominacion() + ": "
                        + TicketMonedaVenta.formato(TicketMonedaVenta.totalFinal(venta, cobro, totalFinalGs),
                        TicketMonedaVenta.decimales(venta)));
            }
            
            // Agregar detalles de pago por moneda
            if (cobro != null) {
                List<CobroDetalle> cobroDetalles = cobroDetalleService.findByCobroId(cobro.getId());
                
                // Filtrar solo pagos y vueltos, ignorar descuentos y aumentos
                List<CobroDetalle> pagosYVueltos = new ArrayList<>();
                for (CobroDetalle cd : cobroDetalles) {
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
                    escpos.write("          ");  // espacios para columna moneda (4 chars)
                    escpos.write("   Pago");  // (4 chars)
                    for (int i = 0; i < 9; i++) {  // espacios para completar columna pago (10 chars)
                        escpos.write(" ");
                    }
                    escpos.writeLF("Vuelto");  // (6 chars)
                    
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
                                valorPagoStr = NumberFormat.getNumberInstance(GERMAN).format(pago.getValor().intValue());
                            } else { // Otras monedas (con decimales)
                                valorPagoStr = String.format(GERMAN, "%.2f", pago.getValor());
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
                                        valorVueltoStr = NumberFormat.getNumberInstance(GERMAN).format(vueltoAbsoluto.intValue());
                                    } else { // Otras monedas (con decimales)
                                        valorVueltoStr = String.format(GERMAN, "%.2f", vueltoAbsoluto);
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
                                valorVueltoStr = NumberFormat.getNumberInstance(GERMAN).format(vueltoAbsoluto.intValue());
                            } else {
                                valorVueltoStr = String.format(GERMAN, "%.2f", vueltoAbsoluto);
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
            
            escpos.writeLF("--------------------------------");
            if (pagare != null && pagare == true) {
                PagareTicket.escribir(escpos, center, venta, sucursal, local, itens);
            } else {
                if (sucursal != null && sucursal.getNroDelivery() != null) {
                    escpos.write(center, "Delivery? Escanea el codigo qr o escribinos al ");
                    escpos.writeLF(center, sucursal.getNroDelivery());
                }
                if (sucursal.getNroDelivery() != null && sucursal.getNroDelivery().contains("595")) {
                    escpos.write(qrCode.setSize(5).setJustification(EscPosConst.Justification.Center),
                            "wa.me/" + sucursal.getNroDelivery());
                }
            }

            escpos.feed(1);
            escpos.writeLF(center.setBold(true), "GRACIAS POR LA PREFERENCIA");
            escpos.feed(5);
            escpos.cut(EscPos.CutMode.FULL);
            try {
                // Cierra la salida de este request (no un campo compartido). Con esperarEnvio confirma que salio.
                escpos.close();
                ok = true;
            } catch (IOException ioe) {
                log.warn("No se pudo imprimir el ticket de la venta {}: {}", venta.getId(), ioe.getMessage());
                ok = false;
            }
        }
        return ok;
    }

    @Transactional
     public Venta saveVentaDelivery(VentaInput ventaInput, DeliveryInput deliveryInput, List<CobroDetalleInput> cobroDetalleList, VentaCreditoInput ventaCreditoInput, List<VentaCreditoCuotaInput> ventaCreditoCuotaInputList) {
         // Fuera del try, que se come el mensaje: la venta tiene que ser la del delivery, y de la caja del que cobra.
         Venta venta = ventaInput != null && ventaInput.getId() != null
                 ? service.findById(ventaInput.getId()).orElse(null) : null;
         Delivery delivery = deliveryInput != null && deliveryInput.getId() != null
                 ? deliveryService.findById(deliveryInput.getId()).orElse(null) : null;
         if (venta == null || delivery == null) throw new GraphQLException("Ocurrio un problema.");
         if (venta.getDelivery() == null || !delivery.getId().equals(venta.getDelivery().getId())) {
             throw new GraphQLException("La venta no corresponde a este delivery");
         }
         pdvCajaService.exigirAccesoARegistroDeCaja(venta.getCaja());
         // Sobre las lineas que llegan y las ya guardadas una a una, antes del descarte de descuentos repetidos.
         if (ventaCreditoInput != null && venta.getCobro() != null)
             exigirConvenioSolo(ventaCreditoInput.getClienteId(), cobroDetalleList,
                     cobroDetalleService.findByCobroId(venta.getCobro().getId()));
         // Los items del delivery ya estan guardados: se leen de la base. Habilita el convenio o el cliente de la venta.
         precioReservadoValidador.exigir(ventaCreditoInput != null ? ventaCreditoInput.getClienteId()
                         : (venta.getCliente() != null ? venta.getCliente().getId() : null),
                 ventaItemService.findByVentaId(venta.getId()).stream()
                         .map(vi -> vi.getPrecioVenta() != null ? vi.getPrecioVenta().getId() : null)
                         .collect(Collectors.toList()));
         VentaEstado estadoAnterior = venta.getEstado();
         try {
             venta.setEstado(VentaEstado.CONCLUIDA);
             venta.setSucursalId(delivery.getSucursalId());
             venta.setUsuario(delivery.getUsuario());
             delivery.setEstado(DeliveryEstado.CONCLUIDO);
              delivery.setFechaConcluido(LocalDateTime.now());
              List<CobroDetalle> existingDetails = cobroDetalleService.findByCobroId(venta.getCobro().getId());
              boolean discountApplied = false;
              for (CobroDetalle d : existingDetails) {
                  if (d.getDescuento() != null && d.getDescuento()) {
                      discountApplied = true;
                      break;
                  }
              }
              for (CobroDetalleInput cd : cobroDetalleList) {
                  // Un descuento sin monto se descarta en guardarDetalle: no cuenta como el descuento (#286)
                  if (cd.getDescuento() != null && cd.getDescuento() && cd.getValor() != null) {
                      if (discountApplied) continue;
                      discountApplied = true;
                  }
                  cd.setCobroId(venta.getCobro().getId());
                 cd.setUsuarioId(delivery.getUsuario().getId());
                 cd.setSucursalId(delivery.getSucursalId());
                 cobroDetalleGraphQL.guardarDetalle(cd);
             }
             if (ventaCreditoInput != null) {
                 ventaCreditoInput.setVentaId(venta.getId());
                 VentaCredito ventaCredito = ventaCreditoGraphQL.saveVentaCredito(ventaCreditoInput, ventaCreditoCuotaInputList);
                 venta.setCliente(ventaCredito.getCliente());
             }
             deliveryService.save(delivery);
             Venta guardada = service.save(venta);
             emitirConcluida(estadoAnterior, guardada, null);
             return guardada;
         } catch (Exception e) {
             e.printStackTrace();
             throw new GraphQLException("Ocurrio un problema, favor contactar con RRHH");
         }
     }

    /**
     * Las lineas descuento no cuentan como forma de pago; las demas (en delivery, las que llegan y las ya guardadas,
     * sin contar dos veces una guardada que vuelve en la lista) tienen que ser CONVENIO. Montos en la moneda de la
     * empresa (valor x cambio, cambio null = 1, como {@link AjusteCobro}).
     */
    /**
     * El cliente que puede habilitar un precio reservado: el del convenio (misma condicion con la que se
     * guarda el credito) o, si no, el de la venta. No depende de {@code facturar}: con "Finalizar con
     * factura" el escritorio emite la factura antes y manda facturar=false con el cliente de la factura,
     * y con facturar=true el filial factura a nombre del cliente de la venta (#473). En el POS la venta
     * solo lleva cliente por convenio o por factura. Sin cliente (o el 0, consumidor final) no habilita.
     */
    static Long clienteHabilitante(VentaInput ventaInput, VentaCreditoInput ventaCreditoInput,
                                   List<VentaCreditoCuotaInput> cuotas) {
        if (ventaCreditoInput != null && cuotas != null) return ventaCreditoInput.getClienteId();
        return ventaInput != null ? ventaInput.getClienteId() : null;
    }

    private void exigirConvenioSolo(Long clienteId, List<CobroDetalleInput> entrantes, List<CobroDetalle> guardadas) {
        List<String> formasPago = new ArrayList<>();
        boolean conDescuento = false;
        double descuento = 0d;
        double resto = 0d;
        Set<Long> idsGuardadas = new HashSet<>();
        for (CobroDetalle cd : guardadas) {
            if (cd.getId() != null) idsGuardadas.add(cd.getId());
            boolean esDescuento = Boolean.TRUE.equals(cd.getDescuento());
            double monto = enMonedaEmpresa(cd.getValor(), cd.getCambio());
            if (esDescuento) {
                conDescuento = true;
                descuento += monto;
            } else {
                formasPago.add(cd.getFormaPago() != null ? cd.getFormaPago().getDescripcion() : null);
                resto += monto;
            }
        }
        for (CobroDetalleInput cd : entrantes != null ? entrantes : Collections.<CobroDetalleInput>emptyList()) {
            if (cd.getId() != null && idsGuardadas.contains(cd.getId())) continue;
            boolean esDescuento = Boolean.TRUE.equals(cd.getDescuento());
            double monto = enMonedaEmpresa(cd.getValor(), cd.getCambio());
            if (esDescuento) {
                conDescuento = true;
                descuento += monto;
            } else {
                formasPago.add(cd.getFormaPagoId() == null ? null
                        : formaPagoService.findById(cd.getFormaPagoId()).map(FormaPago::getDescripcion).orElse(null));
                resto += monto;
            }
        }
        BigDecimal topeCliente = conDescuento ? topeDescuentoValidator.topePropio(clienteId) : null;
        exigirConvenioSolo(formasPago, conDescuento, descuento, resto + descuento, topeCliente);
    }

    private static double enMonedaEmpresa(Double valor, Double cambio) {
        if (valor == null) return 0d;
        return Math.abs(valor * (cambio != null ? cambio : 1d));
    }

    /**
     * Una venta por convenio se paga solo por convenio, en cualquier orden y por cualquier monto. Descuento solo si el
     * cliente del credito tiene tope propio ({@code topeCliente}, null = no tiene) y sin pasarlo, medido sobre
     * {@code totalSinDescontar}.
     */
    static void exigirConvenioSolo(List<String> formasPago, boolean conDescuento, double descuento,
            double totalSinDescontar, BigDecimal topeCliente) {
        if (conDescuento && topeCliente == null) {
            throw new GraphQLException("No se puede aplicar descuento a una venta por convenio.");
        }
        for (String formaPago : formasPago) {
            if (!"CONVENIO".equals(formaPago)) {
                throw new GraphQLException("El convenio solo se puede usar como \u00fanica forma de pago.");
            }
        }
        if (conDescuento && TopeDescuentoFacturaValidator.superaTope(descuento, totalSinDescontar, topeCliente)) {
            throw new GraphQLException(TopeDescuentoFacturaValidator.mensajeTope(topeCliente));
        }
    }

    public Page<Venta> ventasPorCajaId(Long idVenta, Long idCaja, Integer page, Integer size, Boolean asc, Long sucId,
            Long formaPago, VentaEstado estado, Boolean isDelivery, Long monedaId, Boolean conDescuento, Boolean conAumento) {
        if (idVenta != null) {
            Venta venta = service.findById(idVenta).orElse(null);
            // El control va por la caja de la venta: idVenta no tiene por que ser de idCaja.
            if (venta != null) pdvCajaService.exigirAccesoARegistroDeCaja(venta.getCaja());
            return new PageImpl<>(Arrays.asList(venta), PageRequest.of(0, 1), 1);
        }
        // TODO: Implementar filtro por conAumento cuando sea necesario
        pdvCajaService.exigirAccesoACaja(idCaja);
        return service.findByCajaId(new EmbebedPrimaryKey(idCaja, sucId), page, size, asc, formaPago, estado,
                isDelivery, monedaId);
    }

    public Boolean cancelarVenta(Long id, Long sucId) {
        Venta venta = service.findById(id).orElse(null);
        if (venta != null && venta.getEstado() != VentaEstado.CANCELADA) {
            return service.cancelarVenta(venta);
        }
        return false;
    }

    /**
     * Devuelve {@code true} solo si el papel salio; si no, el motivo como error (#213). Antes, con factura
     * devolvia false aunque imprimiera y sin factura true aunque fallara.
     */
    public Boolean reimprimirVenta(Long id, String printerName, String local, Long sucId) throws Exception {
        Venta venta = service.findById(id).orElse(null);
        if (venta == null) {
            throw new GraphQLException("Venta no encontrada");
        }
        pdvCajaService.exigirAccesoARegistroDeCaja(venta.getCaja());
        FacturaLegal facturaLegal = facturaLegalService.findByVentaId(venta.getId());
        if (facturaLegal != null) {
            if (!Boolean.TRUE.equals(facturaLegalGraphQL.reimprimirFacturaLegal(facturaLegal.getId(), sucId, printerName))) {
                throw new GraphQLException("No se pudo reimprimir la factura");
            }
            return true;
        }
        Cobro cobro = venta.getCobro() != null ? cobroGraphQL.cobro(venta.getCobro().getId(), null).orElse(null) : null;
        if (cobro == null) {
            throw new GraphQLException("La venta no tiene cobro");
        }
        List<VentaItem> ventaItemList = ventaItemGraphQL.ventaItemListPorVentaId(venta.getId(), null);
        List<CobroDetalleInput> cobroDetalleList = new ArrayList<>();
        Delivery delivery = venta.getDelivery();
        Boolean impreso;
        try {
            impreso = printTicket58mm(venta, cobro, ventaItemList, cobroDetalleList, true, printerName, local,
                    null, null, delivery, null, true);
        } catch (IOException e) {
            // Un ticket grande avisa ya en el write; sin esto llegaba como UndeclaredThrowableException sin motivo.
            throw new GraphQLException("No se pudo reimprimir el ticket: " + e.getMessage());
        }
        if (!Boolean.TRUE.equals(impreso)) {
            throw new GraphQLException("No se pudo reimprimir el ticket");
        }
        return true;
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
     * Reimprime por la impresora del filial los tickets de sorteo de una venta, marcados REIMPRESION.
     * No crea participaciones: solo vuelve a imprimir las ya registradas.
     */
    public Boolean reimprimirSorteo(Long ventaId, String printerName, String local) {
        Venta venta = service.findById(ventaId)
                .orElseThrow(() -> new GraphQLException("La venta " + ventaId + " no existe"));
        pdvCajaService.exigirAccesoARegistroDeCaja(venta.getCaja());
        List<SorteoTicketDto> tickets = sorteoParticipacionService.ticketsDeVenta(ventaId, true);
        if (tickets == null || tickets.isEmpty()) {
            throw new GraphQLException("La venta " + ventaId + " no tiene tickets de sorteo");
        }
        return impresionService.printSorteoTickets(tickets, printerName, local, null);
    }

}
