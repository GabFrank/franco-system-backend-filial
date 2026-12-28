package com.franco.dev.service.impresion;

import com.franco.dev.domain.administrativo.Marcacion;
import com.franco.dev.domain.empresarial.Sucursal;
import com.franco.dev.domain.personas.Usuario;
import com.franco.dev.graphql.financiero.input.PdvCajaBalanceDto;
import com.franco.dev.domain.financiero.Cambio;
import com.franco.dev.repository.financiero.CambioRepository;
import com.franco.dev.service.empresarial.SucursalService;
import com.franco.dev.service.financiero.TimbradoDetalleService;
import com.franco.dev.service.impresion.dto.GastoDto;
import com.franco.dev.service.impresion.dto.RetiroDto;
import com.franco.dev.service.impresion.dto.SenaCuponDto;
import com.franco.dev.service.impresion.dto.SorteoTicketDto;
import com.franco.dev.service.utils.ImageService;
import com.franco.dev.service.utils.PrintingService;
import com.franco.dev.utilitarios.print.QrTicket;
import com.franco.dev.utilitarios.print.escpos.EscPos;
import com.franco.dev.utilitarios.print.escpos.EscPosConst;
import com.franco.dev.utilitarios.print.escpos.Style;
import com.franco.dev.utilitarios.print.escpos.barcode.QRCode;
import com.franco.dev.utilitarios.print.escpos.image.*;
import com.franco.dev.utilitarios.print.output.PrinterOutputStream;
import com.franco.dev.utilitarios.DateUtils;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import net.sf.jasperreports.engine.*;
import net.sf.jasperreports.engine.data.JRBeanCollectionDataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import javax.print.PrintService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.NumberFormat;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.franco.dev.service.utils.PrintingService.resize;

@Service
public class ImpresionService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ImpresionService.class);

    public static DateTimeFormatter shortDate = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    public static DateTimeFormatter shortDateTime = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
    @Autowired
    private ImageService imageService;
    @Autowired
    private PrintingService printingService;
    @Autowired
    private SucursalService sucursalService;
    @Autowired
    private CambioRepository cambioRepository;
    @Autowired
    private TimbradoDetalleService timbradoDetalleService;
    private Sucursal sucursal = null;

    private double safeDouble(Double value) {
        return value != null ? value : 0.0;
    }

    /**
     * Guaranies por unidad de la moneda al cierre de la caja (abierta: la ultima cargada), con el criterio del PDV.
     * "-" si no hay o si la consulta falla: la cotizacion nunca deja a la caja sin su ticket.
     */
    private String cotizacionAlCierre(Long monedaId, LocalDateTime fechaCierre) {
        try {
            Cambio cambio = fechaCierre != null ? cambioRepository.findUltimoHasta(monedaId, fechaCierre)
                    : cambioRepository.findLastByCambioId(monedaId);
            if (cambio != null && cambio.getValorEnGs() != null && cambio.getValorEnGs() > 0) {
                return NumberFormat.getNumberInstance(Locale.GERMAN).format(cambio.getValorEnGs());
            }
        } catch (Exception e) {
            log.warn("No se pudo leer la cotizacion de la moneda {}: {}", monedaId, e.getMessage());
        }
        return "-";
    }

    public Boolean printBalance(PdvCajaBalanceDto balanceDto, String printerName, String local) {
        return printBalance(balanceDto, printerName, local, null);
    }

    /**
     * Con {@code destino != null} el ticket se escribe ahi y NO se busca impresora: es la impresion
     * desde el cliente (el desktop recibe los bytes y los imprime en su impresora local). Con
     * {@code destino == null} hace exactamente lo de siempre.
     */
    public Boolean printBalance(PdvCajaBalanceDto balanceDto, String printerName, String local, OutputStream destino) {
        return printBalance(balanceDto, printerName, local, destino, false);
    }

    /** {@code esperarEnvio}: el cierre confirma que el ticket salio y si no devuelve false (reimpresion). */
    public Boolean printBalance(PdvCajaBalanceDto balanceDto, String printerName, String local, OutputStream destino,
            boolean esperarEnvio) {
        try {
            PrintService impresora = null;
            if (destino == null) {
                // Sin impresora no se usa la de otra caja (#226): no se imprime y se avisa
                if (printerName == null) {
                    log.warn("Balance sin impresora de tickets, no se imprime. cajaId={}", balanceDto.getIdCaja());
                    return false;
                }
                impresora = printingService.getPrintService(printerName);
            }
            if (destino != null || impresora != null) {
                // Antes de abrir la salida: un error a mitad del ticket lo dejaria cortado
                String cotizacionRs = cotizacionAlCierre(2L, balanceDto.getFechaCierre());
                String cotizacionDs = cotizacionAlCierre(3L, balanceDto.getFechaCierre());
                OutputStream salida = destino != null ? destino : salidaA(impresora, esperarEnvio);
                // creating the EscPosImage, need buffered image and algorithm.
                DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
                //Styles
                Style center = new Style().setJustification(EscPosConst.Justification.Center);

                QRCode qrCode = new QRCode();

                BufferedImage imageBufferedImage = ImageIO.read(new File(imageService.storageDirectoryPath + "logo.png"));
                imageBufferedImage = resize(imageBufferedImage, 200, 100);
                BitImageWrapper imageWrapper = new BitImageWrapper();
                EscPos escpos = new EscPos(salida);
                Bitonal algorithm = new BitonalThreshold();
                EscPosImage escposImage = new EscPosImage(new CoffeeImageImpl(imageBufferedImage), algorithm);
                imageWrapper.setJustification(EscPosConst.Justification.Center);
                escpos.feed(5);
                escpos.write(imageWrapper, escposImage);
//                escpos.writeLF(center.setBold(true), "SUC. CENTRO");
//                escpos.writeLF(center, "Salto del Guairá");
                if (balanceDto.getSucursal() != null) {
                    escpos.writeLF(center, "Suc: " + balanceDto.getSucursal().getNombre());
                }
                if (local != null) {
                    escpos.writeLF(center, "Local: " + local);
                }
                escpos.writeLF(center.setBold(true), "Caja: " + balanceDto.getIdCaja());
                if (balanceDto.getUsuario().getPersona().getNombre().length() > 23) {
                    escpos.writeLF("Cajero: " + balanceDto.getUsuario().getPersona().getNombre().substring(0, 23));
                } else {
                    escpos.writeLF("Cajero: " + balanceDto.getUsuario().getPersona().getNombre());
                }
                escpos.writeLF("Fecha Apertura: " + balanceDto.getFechaApertura().format(formatter));
                // Una caja abierta todavía no tiene cierre.
                escpos.writeLF("Fecha Cierre: " + (balanceDto.getFechaCierre() != null
                        ? balanceDto.getFechaCierre().format(formatter) : "ABIERTA"));
                escpos.writeLF("--------------------------------");
                escpos.writeLF(center, "VALORES DE APERTURA");
                escpos.write("Guaranies G$: ");
                String valorGsAper = NumberFormat.getNumberInstance(Locale.GERMAN).format((int) safeDouble(balanceDto.getTotalGsAper()));
                for (int i = 18; i > valorGsAper.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorGsAper);
                escpos.write("Reales R$: ");
                String valorRsAper = String.format("%.2f", safeDouble(balanceDto.getTotalRsAper()));
                for (int i = 21; i > valorRsAper.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorRsAper);
                escpos.write("Dolares D$: ");
                String valorDsAper = String.format("%.2f", safeDouble(balanceDto.getTotalDsAper()));
                for (int i = 20; i > valorDsAper.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorDsAper);
                escpos.writeLF("--------------------------------");
                escpos.writeLF(center, "VALORES DE CIERRE");
                escpos.write("Guaranies G$: ");
                String valorGsCierre = NumberFormat.getNumberInstance(Locale.GERMAN).format((int) safeDouble(balanceDto.getTotalGsCierre()));
                for (int i = 18; i > valorGsCierre.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorGsCierre);
                escpos.write("Reales R$: ");
                String valorRsCierre = String.format("%.2f", safeDouble(balanceDto.getTotalRsCierre()));
                for (int i = 21; i > valorRsCierre.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorRsCierre);
                escpos.write("Dolares D$: ");
                String valorDsCierre = String.format("%.2f", safeDouble(balanceDto.getTotalDsCierre()));
                for (int i = 20; i > valorDsCierre.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorDsCierre);
                escpos.writeLF("--------------------------------");
                escpos.writeLF(center, "VALORES DE TARJETA");
                escpos.write("Guaranies G$: ");
                String valorTarjeta = NumberFormat.getNumberInstance(Locale.GERMAN).format((int) safeDouble(balanceDto.getTotalTarjeta()));
                for (int i = 18; i > valorTarjeta.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorTarjeta);
                escpos.write("Reales R$: ");
                String valorTarjetaRs = String.format("%.2f", safeDouble(balanceDto.getTotalTarjetaRs()));
                for (int i = 21; i > valorTarjetaRs.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorTarjetaRs);
                escpos.write("Dolares D$: ");
                String valorTarjetaDs = String.format("%.2f", safeDouble(balanceDto.getTotalTarjetaDs()));
                for (int i = 20; i > valorTarjetaDs.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorTarjetaDs);
                escpos.writeLF("--------------------------------");
                escpos.writeLF(center, "VALORES DE TRANSFERENCIA");
                escpos.write("Guaranies G$: ");
                String valorTransferencia = NumberFormat.getNumberInstance(Locale.GERMAN).format((int) safeDouble(balanceDto.getTotalTransferencia()));
                for (int i = 18; i > valorTransferencia.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorTransferencia);
                escpos.write("Reales R$: ");
                String valorTransferenciaRs = String.format("%.2f", safeDouble(balanceDto.getTotalTransferenciaRs()));
                for (int i = 21; i > valorTransferenciaRs.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorTransferenciaRs);
                escpos.write("Dolares D$: ");
                String valorTransferenciaDs = String.format("%.2f", safeDouble(balanceDto.getTotalTransferenciaDs()));
                for (int i = 20; i > valorTransferenciaDs.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorTransferenciaDs);
                escpos.writeLF("--------------------------------");
                escpos.writeLF(center, "VALORES DE CREDITO");
                escpos.write("Guaranies G$: ");
                String valorCredito = NumberFormat.getNumberInstance(Locale.GERMAN).format((int) safeDouble(balanceDto.getTotalCredito()));
                for (int i = 18; i > valorCredito.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorCredito);
                escpos.writeLF("--------------------------------");
                escpos.writeLF(center, "VALORES DE RETIRO");
                String valorGsRetiro = NumberFormat.getNumberInstance(Locale.GERMAN).format((int) safeDouble(balanceDto.getTotalRetiroGs()));
                escpos.write("Guaranies G$: ");
                for (int i = 18; i > valorGsRetiro.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorGsRetiro);
                String valorRsRetiro = String.format("%.2f", safeDouble(balanceDto.getTotalRetiroRs()));
                escpos.write("Reales R$: ");
                for (int i = 21; i > valorRsRetiro.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorRsRetiro);
                String valorDsRetiro = String.format("%.2f", safeDouble(balanceDto.getTotalRetiroDs()));
                escpos.write("Dolares D$: ");
                for (int i = 20; i > valorDsRetiro.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorDsRetiro);
                escpos.writeLF("--------------------------------");
                escpos.writeLF(center, "VALORES DE GASTO");
                String valorGsGasto = NumberFormat.getNumberInstance(Locale.GERMAN).format((int) safeDouble(balanceDto.getTotalGastoGs()));
                escpos.write("Guaranies G$: ");
                for (int i = 18; i > valorGsGasto.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorGsGasto);
                String valorRsGasto = String.format("%.2f", safeDouble(balanceDto.getTotalGastoRs()));
                escpos.write("Reales R$: ");
                for (int i = 21; i > valorRsGasto.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorRsGasto);
                String valorDsGasto = String.format("%.2f", safeDouble(balanceDto.getTotalGastoDs()));
                escpos.write("Dolares D$: ");
                for (int i = 20; i > valorDsGasto.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorDsGasto);
                escpos.writeLF("--------------------------------");
                escpos.writeLF(center, "DIFERENCIA");
                String valorGsDiferencia = NumberFormat.getNumberInstance(Locale.GERMAN).format((int) safeDouble(balanceDto.getDiferenciaGs()));
                escpos.write("Guaranies G$: ");
                for (int i = 18; i > valorGsDiferencia.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorGsDiferencia);
                String valorRsDiferencia = String.format("%.2f", safeDouble(balanceDto.getDiferenciaRs()));
                escpos.write("Reales R$: ");
                for (int i = 21; i > valorRsDiferencia.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorRsDiferencia);
                String valorDsDiferencia = String.format("%.2f", safeDouble(balanceDto.getDiferenciaDs()));
                escpos.write("Dolares D$: ");
                for (int i = 20; i > valorDsDiferencia.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorDsDiferencia);
                escpos.writeLF("--------------------------------");
                escpos.writeLF(center, "COTIZACION DEL DIA");
                escpos.writeLF(String.format("Reales R$: %21s", cotizacionRs));
                escpos.writeLF(String.format("Dolares D$: %20s", cotizacionDs));
//                escpos.writeLF("--------------------------------");
//                escpos.writeLF(center, "VENTA TOTAL");
//                String valorGsVenta = NumberFormat.getNumberInstance(Locale.GERMAN).format((int) safeDouble(balanceDto.getTotalVentaGs()));
//                escpos.write("Guaranies G$: ");
//                for (int i = 18; i > valorGsVenta.length(); i--) {
//                    escpos.write(" ");
//                }
//                escpos.writeLF(valorGsVenta);
//                String valorRsVenta = String.format("%.2f", safeDouble(balanceDto.getTotalVentaRs()));
//                escpos.write("Reales R$: ");
//                for (int i = 21; i > valorRsVenta.length(); i--) {
//                    escpos.write(" ");
//                }
//                escpos.writeLF(valorRsVenta);
//                String valorDsVenta = String.format("%.2f", safeDouble(balanceDto.getTotalVentaDs()));
//                escpos.write("Dolares D$: ");
//                for (int i = 20; i > valorDsVenta.length(); i--) {
//                    escpos.write(" ");
//                }
//                escpos.writeLF(valorDsVenta);
                escpos.writeLF("--------------------------------");
                escribirQr(escpos, QrTicket.caja(
                        balanceDto.getSucursal() != null ? balanceDto.getSucursal().getId() : null, balanceDto.getIdCaja()));
                escpos.feed(4);
                escpos.writeLF(center, ".......................");
                escpos.writeLF(center, "FIRMA");
                if (balanceDto.getUsuario().getPersona().getNombre().length() > 23) {
                    escpos.writeLF(center, balanceDto.getUsuario().getPersona().getNombre().substring(0, 23));
                } else {
                    escpos.writeLF(center, balanceDto.getUsuario().getPersona().getNombre());
                }
                escpos.feed(5);
                escpos.cut(EscPos.CutMode.FULL);
                escpos.close();
                return true;
            }
        } catch (IOException e) {
            log.warn("No se pudo imprimir el balance: {}", e.getMessage());
            return false;
        }
        return false;
    }

    /**
     * QR para el lector de caja mayor (ver {@link QrTicket}). Es un extra del ticket: si falla, el ticket
     * sale sin QR. Nunca debe cortar la impresion, porque saveRetiro imprime dentro de su transaccion y
     * una excepcion aca desharia el retiro.
     */
    static void escribirQr(EscPos escpos, String codigo) {
        if (codigo == null) return;
        try {
            escpos.feed(1);
            escpos.write(new QRCode().setSize(6).setJustification(EscPosConst.Justification.Center), codigo);
        } catch (Exception e) {
            log.warn("No se pudo imprimir el QR {}: {}", codigo, e.getMessage());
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


    public Boolean printGasto(GastoDto gastoDto, String printerName, String local) {
        return printGasto(gastoDto, printerName, local, null);
    }

    /**
     * Con {@code destino != null} el ticket se escribe ahi y NO se busca impresora: es la impresion
     * desde el cliente (el desktop recibe los bytes y los imprime en su impresora local). Con
     * {@code destino == null} hace exactamente lo de siempre.
     */
    public Boolean printGasto(GastoDto gastoDto, String printerName, String local, OutputStream destino) {
        return printGasto(gastoDto, printerName, local, destino, false);
    }

    /**
     * {@code false} si no hay impresora o no se pudo imprimir (antes se tragaba en silencio). Con
     * {@code esperarEnvio} el cierre confirma que el ticket salio (reimpresion).
     */
    public Boolean printGasto(GastoDto gastoDto, String printerName, String local, OutputStream destino,
            boolean esperarEnvio) {
        try {
            PrintService impresora = destino == null ? printingService.getPrintService(printerName) : null;
            if (destino != null || impresora != null) {
                OutputStream salida = destino != null ? destino : salidaA(impresora, esperarEnvio);
                // creating the EscPosImage, need buffered image and algorithm.
                DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
                //Styles
                Style center = new Style().setJustification(EscPosConst.Justification.Center);

                QRCode qrCode = new QRCode();

                BufferedImage imageBufferedImage = ImageIO.read(new File(imageService.storageDirectoryPath + "logo.png"));
                imageBufferedImage = resize(imageBufferedImage, 200, 100);
                BitImageWrapper imageWrapper = new BitImageWrapper();
                EscPos escpos = new EscPos(salida);
                Bitonal algorithm = new BitonalThreshold();
                EscPosImage escposImage = new EscPosImage(new CoffeeImageImpl(imageBufferedImage), algorithm);
                imageWrapper.setJustification(EscPosConst.Justification.Center);
                escpos.feed(5);
                escpos.write(imageWrapper, escposImage);
                if (gastoDto.getReimpresion() == true) escpos.writeLF(center, "REIMPRESION");
                if (sucursalService.sucursalActual() != null) {
                    escpos.writeLF(center, "Suc: " + sucursalService.sucursalActual().getNombre());
                }
                if (local != null) {
                    escpos.writeLF(center, "Local: " + local);
                }
                escpos.writeLF(center.setBold(true), "Gasto: " + gastoDto.getId());
                escpos.writeLF(center.setBold(true), "Caja: " + gastoDto.getCajaId());
                if (gastoDto.getUsuario().getPersona().getNombre().length() > 23) {
                    escpos.writeLF("Cajero: " + gastoDto.getUsuario().getPersona().getNombre().substring(0, 23));
                } else {
                    escpos.writeLF("Cajero: " + gastoDto.getUsuario().getPersona().getNombre());
                }
                String autorizador = nombreAutorizadorGasto(gastoDto);
                if (autorizador != null) {
                    String linea = "Autorizado por: " + autorizador;
                    if (linea.length() <= 32) {
                        escpos.writeLF(linea);
                    } else {
                        escpos.writeLF("Autorizado por:");
                        escpos.writeLF(autorizador.length() > 32 ? autorizador.substring(0, 32) : autorizador);
                    }
                }
                escpos.writeLF("Fecha " + gastoDto.getFecha().format(formatter));
                String tipoGastoTexto = "SIN TIPO DE GASTO";
                if (gastoDto.getTipoGasto() != null) {
                    String tipoId = gastoDto.getTipoGasto().getId() != null ? gastoDto.getTipoGasto().getId().toString() : "N/A";
                    String tipoDesc = gastoDto.getTipoGasto().getDescripcion() != null
                            ? gastoDto.getTipoGasto().getDescripcion().toUpperCase()
                            : "SIN DESCRIPCION";
                    tipoGastoTexto = "Tipo " + tipoId + " - " + tipoDesc;
                }
                escpos.writeLF(new Style().setBold(true), tipoGastoTexto);
                if (gastoDto.getObservacion() != null) {
                    escpos.writeLF("Obs: " + gastoDto.getObservacion().toUpperCase());
                }
                escpos.writeLF("--------------------------------");
                escpos.writeLF(center, "VALORES DE GASTO");
                escpos.write("Guaranies G$: ");
                String valorGsAper = NumberFormat.getNumberInstance(Locale.GERMAN).format((int) safeDouble(gastoDto.getRetiroGs()));
                for (int i = 18; i > valorGsAper.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorGsAper);
                escpos.write("Reales R$: ");
                String valorRsAper = String.format("%.2f", safeDouble(gastoDto.getRetiroRs()));
                for (int i = 21; i > valorRsAper.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorRsAper);
                escpos.write("Dolares D$: ");
                String valorDsAper = String.format("%.2f", safeDouble(gastoDto.getRetiroDs()));
                for (int i = 20; i > valorDsAper.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorDsAper);
                escpos.writeLF("--------------------------------");
                escpos.feed(4);
                escpos.writeLF(center, ".......................");
                escpos.writeLF(center, "FIRMA RESPONSABLE");
                if (gastoDto.getResponsable().getPersona().getNombre().length() > 23) {
                    escpos.writeLF(center, gastoDto.getResponsable().getPersona().getNombre().substring(0, 23));
                } else {
                    escpos.writeLF(center, gastoDto.getResponsable().getPersona().getNombre());
                }
                // Sin firma de autorizacion: quien autoriza suele ser administrativo y no esta en la
                // sucursal; su nombre ya va en "Autorizado por" debajo del cajero.
                escpos.feed(5);
                escpos.cut(EscPos.CutMode.FULL);
                escpos.close();
                return true;
            }
        } catch (IOException e) {
            log.warn("No se pudo imprimir el gasto: {}", e.getMessage());
            return false;
        }
        log.warn("No se pudo imprimir el gasto: no se encontro la impresora {}", printerName);
        return false;
    }

    /**
     * Quien autorizo el gasto: el autorizador de la solicitud (pre_gasto) y, si no sale de una solicitud,
     * el funcionario que lo autorizo en la caja. Null si nadie lo autorizo.
     */
    static String nombreAutorizadorGasto(GastoDto gastoDto) {
        String nombre = gastoDto.getAutorizadoPorSolicitud();
        if ((nombre == null || nombre.trim().isEmpty()) && gastoDto.getAutorizadoPor() != null
                && gastoDto.getAutorizadoPor().getPersona() != null) {
            nombre = gastoDto.getAutorizadoPor().getPersona().getNombre();
        }
        return nombre == null || nombre.trim().isEmpty() ? null : nombre.trim().toUpperCase();
    }

    public void printVueltoGasto(GastoDto gastoDto) {
//        try {
//            printService = PrinterOutputStream.getPrintServiceByName("TICKET58");
//            if (printService != null) {
//                printerOutputStream = new PrinterOutputStream(printService);
//                // creating the EscPosImage, need buffered image and algorithm.
//                DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
//                //Styles
//                Style center = new Style().setJustification(EscPosConst.Justification.Center);
//
//                QRCode qrCode = new QRCode();
//
//                BufferedImage imageBufferedImage = ImageIO.read(new File(imageService.storageDirectoryPath + "logo.png"));
//                imageBufferedImage = resize(imageBufferedImage, 200, 100);
//                RasterBitImageWrapper imageWrapper = new RasterBitImageWrapper();
//                EscPos escpos = new EscPos(printerOutputStream);
//                Bitonal algorithm = new BitonalThreshold();
//                EscPosImage escposImage = new EscPosImage(new CoffeeImageImpl(imageBufferedImage), algorithm);
//                imageWrapper.setJustification(EscPosConst.Justification.Center);
//                escpos.write(imageWrapper, escposImage);
//                if (sucursalService.sucursalActual() != null) {
//                    escpos.writeLF(center, "Suc: " + sucursalService.sucursalActual().getNombre());
//                }
//                escpos.writeLF(center.setBold(true), "Gasto: " + gastoDto.getId());
//                if (gastoDto.getUsuario().getPersona().getNombre().length() > 23) {
//                    escpos.writeLF("Cajero: " + gastoDto.getUsuario().getPersona().getNombre().substring(0, 23));
//                } else {
//                    escpos.writeLF("Cajero: " + gastoDto.getUsuario().getPersona().getNombre());
//                }
//                escpos.writeLF("Fecha " + gastoDto.getFecha().format(formatter));
//                escpos.writeLF(new Style().setBold(true), "Tipo " + gastoDto.getTipoGasto().getId() + " - " + gastoDto.getTipoGasto().getDescripcion().toUpperCase());
//                if (gastoDto.getObservacion() != null) {
//                    escpos.writeLF("Obs: " + gastoDto.getObservacion().toUpperCase());
//                }
//                escpos.writeLF("--------------------------------");
//                escpos.writeLF(center, "VALORES DE GASTO");
//                escpos.write("Guaranies G$: ");
//                String valorGsAper = NumberFormat.getNumberInstance(Locale.GERMAN).format((int) safeDouble(gastoDto.getRetiroGs()));
//                for (int i = 18; i > valorGsAper.length(); i--) {
//                    escpos.write(" ");
//                }
//                escpos.writeLF(valorGsAper);
//                escpos.write("Reales R$: ");
//                String valorRsAper = String.format("%.2f", safeDouble(gastoDto.getRetiroRs()));
//                for (int i = 21; i > valorRsAper.length(); i--) {
//                    escpos.write(" ");
//                }
//                escpos.writeLF(valorRsAper);
//                escpos.write("Dolares D$: ");
//                String valorDsAper = String.format("%.2f", safeDouble(gastoDto.getRetiroDs()));
//                for (int i = 20; i > valorDsAper.length(); i--) {
//                    escpos.write(" ");
//                }
//                escpos.writeLF(valorDsAper);
//                escpos.writeLF("--------------------------------");
//                escpos.feed(4);
//                escpos.writeLF(center, ".......................");
//                escpos.writeLF(center, "FIRMA RESPONSABLE");
//                if (gastoDto.getResponsable().getPersona().getNombre().length() > 23) {
//                    escpos.writeLF(center, gastoDto.getResponsable().getPersona().getNombre().substring(0, 23));
//                } else {
//                    escpos.writeLF(center, gastoDto.getResponsable().getPersona().getNombre());
//                }
//                if (gastoDto.getAutorizadoPor() != null) {
//                    escpos.writeLF("--------------------------------");
//                    escpos.feed(4);
//                    escpos.writeLF(center, ".......................");
//                    escpos.writeLF(center, "AUTORIZACION");
//                    if (gastoDto.getAutorizadoPor().getPersona().getNombre().length() > 23) {
//                        escpos.writeLF(center, gastoDto.getAutorizadoPor().getPersona().getNombre().substring(0, 23));
//                    } else {
//                        escpos.writeLF(center, gastoDto.getAutorizadoPor().getPersona().getNombre());
//                    }
//                }
//                escpos.feed(5);
//                escpos.close();
//                printerOutputStream.close();
//            }
//        } catch (IOException e) {
//            e.printStackTrace();
//        }
    }

    public Boolean printRetiro(RetiroDto retiroDto, String printerName, String local, Boolean reimpresion) {
        return printRetiro(retiroDto, printerName, local, reimpresion, null);
    }

    /**
     * Con {@code destino != null} el ticket se escribe ahi y NO se busca impresora: es la impresion
     * desde el cliente (el desktop recibe los bytes y los imprime en su impresora local). Con
     * {@code destino == null} hace exactamente lo de siempre.
     */
    public Boolean printRetiro(RetiroDto retiroDto, String printerName, String local, Boolean reimpresion, OutputStream destino) {
        return printRetiro(retiroDto, printerName, local, reimpresion, destino, false);
    }

    /**
     * {@code false} si no hay impresora o no se pudo imprimir (antes se tragaba en silencio). Con
     * {@code esperarEnvio} el cierre confirma que el ticket salio (reimpresion). Sigue atrapando solo
     * {@link IOException}: no cambia que revierte {@code saveRetiro}.
     */
    public Boolean printRetiro(RetiroDto retiroDto, String printerName, String local, Boolean reimpresion,
            OutputStream destino, boolean esperarEnvio) {
        try {
            PrintService impresora = destino == null ? printingService.getPrintService(printerName) : null;
            if (destino != null || impresora != null) {
                OutputStream salida = destino != null ? destino : salidaA(impresora, esperarEnvio);
                // creating the EscPosImage, need buffered image and algorithm.
                DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
                //Styles
                Style center = new Style().setJustification(EscPosConst.Justification.Center);

                QRCode qrCode = new QRCode();

                BufferedImage imageBufferedImage = ImageIO.read(new File(imageService.storageDirectoryPath + "logo.png"));
                imageBufferedImage = resize(imageBufferedImage, 200, 100);
                BitImageWrapper imageWrapper = new BitImageWrapper();
                EscPos escpos = new EscPos(salida);
                Bitonal algorithm = new BitonalThreshold();
                EscPosImage escposImage = new EscPosImage(new CoffeeImageImpl(imageBufferedImage), algorithm);
                imageWrapper.setJustification(EscPosConst.Justification.Center);
                escpos.feed(5);
                escpos.write(imageWrapper, escposImage);
                if (reimpresion == true) {
                    escpos.writeLF(center, "REIMPRESION");
                }
                if (sucursalService.sucursalActual() != null) {
                    escpos.writeLF(center, "Suc: " + sucursalService.sucursalActual().getNombre());
                }
                if (local != null) {
                    escpos.writeLF(center, "Local: " + local);
                }
                escpos.writeLF(center.setBold(true), "Retiro: " + retiroDto.getId());
                escpos.writeLF(center.setBold(true), "Caja: " + retiroDto.getCajaId());
                if (retiroDto.getUsuario().getPersona().getNombre().length() > 23) {
                    escpos.writeLF("Cajero: " + retiroDto.getUsuario().getPersona().getNombre().substring(0, 23));
                } else {
                    escpos.writeLF("Cajero: " + retiroDto.getUsuario().getPersona().getNombre());
                }
                escpos.writeLF("Fecha " + retiroDto.getFecha().format(formatter));
                escpos.writeLF("--------------------------------");
                escpos.writeLF(center, "VALORES DE RETIRO");
                escpos.write("Guaranies G$: ");
                String valorGsAper = NumberFormat.getNumberInstance(Locale.GERMAN).format((int) safeDouble(retiroDto.getRetiroGs()));
                for (int i = 18; i > valorGsAper.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorGsAper);
                escpos.write("Reales R$: ");
                String valorRsAper = String.format("%.2f", safeDouble(retiroDto.getRetiroRs()));
                for (int i = 21; i > valorRsAper.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorRsAper);
                escpos.write("Dolares D$: ");
                String valorDsAper = String.format("%.2f", safeDouble(retiroDto.getRetiroDs()));
                for (int i = 20; i > valorDsAper.length(); i--) {
                    escpos.write(" ");
                }
                escpos.writeLF(valorDsAper);
                escpos.writeLF("--------------------------------");
                escribirQr(escpos, QrTicket.retiro(retiroDto.getSucursalId(), retiroDto.getId(), retiroDto.getCajaId()));
                escpos.feed(4);
                escpos.writeLF(center, ".......................");
                escpos.writeLF(center, "FIRMA RESPONSABLE");
                if (retiroDto.getResponsable().getPersona().getNombre().length() > 23) {
                    escpos.writeLF(center, retiroDto.getResponsable().getPersona().getNombre().substring(0, 23));
                } else {
                    escpos.writeLF(center, retiroDto.getResponsable().getPersona().getNombre());
                }
                escpos.feed(5);
                escpos.cut(EscPos.CutMode.FULL);
                escpos.close();
                return true;
            }
        } catch (IOException e) {
            log.warn("No se pudo imprimir el retiro: {}", e.getMessage());
            return false;
        }
        log.warn("No se pudo imprimir el retiro: no se encontro la impresora {}", printerName);
        return false;
    }

    /**
     * La seña de un cobro con tarjeta que quedó sin cupón.
     *
     * Un ticket chico que el cajero grapa al cupón de la terminal. Lleva el QR que la pantalla de
     * conciliación escanea para saltar a la fila exacta, y abajo en texto lo mismo, para cuando el
     * QR no se pueda leer --papel mojado, impresión débil-- o no haya lector a mano.
     *
     * Devuelve si se imprimió. A diferencia de {@code printRetiro}, acá el resultado importa: el
     * desktop tiene que poder decirle al cajero que el papel no salió, porque sin papel el cobro
     * queda pendiente y sin forma cómoda de encontrarlo después.
     */
    public Boolean printSenaCupon(SenaCuponDto dto, String printerName, String local) {
        return printSenaCupon(dto, printerName, local, null);
    }

    /**
     * Con {@code destino != null} el ticket se escribe ahi y NO se busca impresora: es la impresion
     * desde el cliente (el desktop recibe los bytes y los imprime en su impresora local). Con
     * {@code destino == null} hace exactamente lo de siempre.
     */
    public Boolean printSenaCupon(SenaCuponDto dto, String printerName, String local, OutputStream destino) {
        return printSenaCupon(dto, printerName, local, destino, false);
    }

    /** {@code esperarEnvio}: un comprobante chico que no sale devuelve false en vez de true. */
    public Boolean printSenaCupon(SenaCuponDto dto, String printerName, String local, OutputStream destino,
            boolean esperarEnvio) {
        try {
            PrintService impresora = null;
            if (destino == null) {
                impresora = printingService.getPrintService(printerName);
                if (impresora == null) return false;
            }
            OutputStream salida = destino != null ? destino : salidaA(impresora, esperarEnvio);
            // Sin el anho: el papel se concilia el mismo dia o el siguiente, y cada caracter que
            // sobra acerca el renglon a los 32 que entran.
            DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd-MM HH:mm");
            // Ojo: Style es mutable y se comparte. printRetiro deja `center` en bold sin querer
            // despues del primer setBold(true); aca el bold se prende y se apaga explicito.
            Style center = new Style().setJustification(EscPosConst.Justification.Center);
            QRCode qrCode = new QRCode();
            EscPos escpos = new EscPos(salida);

            // ⚠️ Este feed NO es decoracion: sin el, la impresora se come los primeros bytes del
            // trabajo --viene de un corte--. Medido con papel el 2026-09-16, cuando el QR iba con el
            // comando nativo: se perdia el `GS` y el resto salia como texto ("(k1E1..."). Desde #282
            // el QR es una imagen ESC *, pero lo que se pierde sigue siendo el comienzo del trabajo.
            escpos.feed(1);

            // Un solo renglon de encabezado. Lo unico que el cajero necesita leer de un vistazo es
            // que este papel no es el ticket del cliente; el resto de las advertencias hacian el
            // comprobante el triple de largo que el ticket de la venta que acompanha.
            escpos.writeLF(center.setBold(true), "NO ENTREGAR AL CLIENTE");

            // El QR va arriba porque es el camino normal: el cajero lo escanea y ya. El texto de
            // abajo existe solo para cuando no se puede leer --papel mojado, impresion debil.
            if (dto.getQr() != null) {
                escpos.write(qrCode.setSize(6).setJustification(EscPosConst.Justification.Center), dto.getQr());
            }

            // Dos renglones y nada mas. `Cobro` es el id de la venta_tarjeta, y es el unico dato que
            // desempata dos cobros de la MISMA venta: sin el, el numero de venta no alcanza. Monto y
            // hora alcanzan para reconocer el papel entre varios sueltos sobre el mostrador.
            StringBuilder ids = new StringBuilder();
            if (dto.getVentaId() != null) ids.append("Venta ").append(dto.getVentaId());
            if (dto.getVentaTarjetaId() != null) {
                if (ids.length() > 0) ids.append(" / ");
                ids.append("Cobro ").append(dto.getVentaTarjetaId());
            }
            if (ids.length() > 0) escpos.writeLF(center.setBold(true), ids.toString());

            StringBuilder pie = new StringBuilder();
            if (dto.getMonto() != null) {
                pie.append(formatearMonto(dto.getMonto(), dto.getDecimales()));
                if (dto.getMonedaSimbolo() != null) pie.append(" ").append(dto.getMonedaSimbolo());
                pie.append("  ");
            }
            pie.append(LocalDateTime.now().format(formatter));
            escpos.writeLF(center.setBold(false), pie.toString());

            escpos.feed(2);
            escpos.cut(EscPos.CutMode.FULL);
            escpos.close();
            return true;
        } catch (Exception e) {
            // Se traga la excepcion a proposito: la venta YA se guardo y el cobro YA se cobro. Que
            // no salga el papel es un problema, pero reventar aca no lo arregla y ademas dejaria al
            // desktop pensando que fallo algo mas grave. El false es lo que el cajero necesita ver.
            return false;
        }
    }

    /** Gs. no lleva decimales y R$ si. Mismo criterio que usa printRetiro por moneda, pero por dato. */
    private String formatearMonto(Double monto, Integer decimales) {
        int d = decimales != null ? decimales : 0;
        if (d <= 0) return NumberFormat.getNumberInstance(Locale.GERMAN).format(monto.longValue());
        return String.format("%." + d + "f", monto);
    }

    private static final int COLUMNAS_SORTEO = 32;
    /** 42 caracteres: el ancho exacto de la fuente B en 58 mm. */
    static final String LINEA_CORTE_SORTEO = "--------------- CORTAR AQUI --------------";

    /**
     * Tickets de participacion de un sorteo: uno por participacion, todos en el mismo trabajo y con
     * corte completo entre uno y otro. Mismo contrato que {@code printSenaCupon}: con
     * {@code destino != null} escribe ahi y no busca impresora; nunca lanza, devuelve false.
     *
     * Papel de 58 mm (32 columnas): todo lo que viene de datos --nombre, descripcion, premios-- se
     * parte en renglones de hasta 32 caracteres. Los textos fijos van sin tildes, como el resto de
     * los tickets ("REIMPRESION"), porque la tabla de caracteres de la impresora no las garantiza.
     */
    public Boolean printSorteoTickets(List<SorteoTicketDto> tickets, String printerName, String local, OutputStream destino) {
        PrinterOutputStream propio = null;
        try {
            if (tickets == null || tickets.isEmpty()) return false;
            PrintService impresora = null;
            if (destino == null) {
                impresora = printingService.getPrintService(printerName);
                if (impresora == null) return false;
            }
            // Con destino (modo FRONTEND) se arma todo en un buffer y se copia al final: si algo falla a
            // mitad de un ticket, al comprobante de la venta no se le pegan bytes a medias.
            ByteArrayOutputStream buffer = destino != null ? new ByteArrayOutputStream() : null;
            OutputStream salida = destino != null ? buffer : (propio = new PrinterOutputStream(impresora));
            DateTimeFormatter fechaCorta = shortDate; // mismo formato dd-MM-yyyy
            DateTimeFormatter fechaHora = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
            // Style es mutable y se comparte: el bold se prende y se apaga explicito en cada uso.
            Style center = new Style().setJustification(EscPosConst.Justification.Center);
            EscPos escpos = new EscPos(salida);

            // El logo se carga una vez; si falta o falla, los tickets salen sin el.
            EscPosImage escposImage = null;
            try {
                BufferedImage logo = ImageIO.read(new File(imageService.storageDirectoryPath + "logo.png"));
                if (logo != null) {
                    escposImage = new EscPosImage(new CoffeeImageImpl(resize(logo, 200, 100)), new BitonalThreshold());
                }
            } catch (Exception ignorado) {
                escposImage = null;
            }

            // Mismo feed de sacrificio que printSenaCupon: viene de un corte y la impresora se come
            // los primeros bytes del trabajo. Basta uno al inicio; los siguientes vienen tras el cut.
            escpos.feed(1);

            for (int i = 0; i < tickets.size(); i++) {
                SorteoTicketDto t = tickets.get(i);
                if (i > 0) escpos.feed(1);
                if (escposImage != null) {
                    BitImageWrapper imageWrapper = new BitImageWrapper();
                    imageWrapper.setJustification(EscPosConst.Justification.Center);
                    escpos.write(imageWrapper, escposImage);
                }
                if (t.isReimpresion()) escpos.writeLF(center.setBold(false), "REIMPRESION");
                escpos.writeLF(center.setBold(true), "SORTEO");
                for (String l : partirSorteo(t.getNombreSorteo(), COLUMNAS_SORTEO)) escpos.writeLF(center.setBold(true), l);
                escpos.writeLF(center.setBold(false), "");
                for (String l : partirSorteo(t.getDescripcion(), COLUMNAS_SORTEO)) escpos.writeLF(center, l);

                if (t.getPremios() != null && !t.getPremios().isEmpty()) {
                    escpos.writeLF("--------------------------------");
                    escpos.writeLF(center.setBold(true), "PREMIOS");
                    escpos.setStyle(new Style());
                    for (String p : t.getPremios()) {
                        List<String> ls = partirSorteo(p, COLUMNAS_SORTEO - 2);
                        for (int k = 0; k < ls.size(); k++) escpos.writeLF((k == 0 ? "- " : "  ") + ls.get(k));
                    }
                }

                escpos.writeLF("--------------------------------");
                if (t.getFechaSorteo() != null) escpos.writeLF("Sorteo: " + t.getFechaSorteo().format(fechaCorta));
                if (t.getSucursal() != null) for (String l : partirSorteo("Suc: " + t.getSucursal(), COLUMNAS_SORTEO)) escpos.writeLF(l);
                if (t.getVentaId() != null) escpos.writeLF("Venta: " + t.getVentaId());
                if (t.getFecha() != null) escpos.writeLF("Fecha: " + t.getFecha().format(fechaHora));
                if (t.getTotalGs() != null) {
                    escpos.writeLF("Total: " + NumberFormat.getNumberInstance(Locale.GERMAN).format(t.getTotalGs().longValue()) + " Gs");
                }

                // Sin «Ticket i de N» ni el código: el cliente no los necesita. El ganador se valida por
                // el número de venta impreso arriba.
                escpos.writeLF("--------------------------------");
                escpos.writeLF(center.setBold(false), "");

                // Sin datos («Imprimir normal» en el POS): el cliente completa nombre y CI/RUC a mano.
                boolean sinNombre = t.getClienteNombre() == null || t.getClienteNombre().trim().isEmpty();
                boolean sinDocumento = t.getClienteDocumento() == null || t.getClienteDocumento().trim().isEmpty();
                if (sinNombre) {
                    escpos.feed(1);
                    escpos.writeLF("Nombre: ______________");
                } else {
                    for (String l : partirSorteo(t.getClienteNombre(), COLUMNAS_SORTEO)) escpos.writeLF(l);
                }
                if (sinDocumento) {
                    escpos.feed(1);
                    escpos.writeLF("CI/RUC: ______________");
                } else {
                    escpos.writeLF("CI/RUC: " + sinTildes(t.getClienteDocumento()));
                }
                escpos.feed(1);
                escpos.writeLF("Telefono: ____________");
                escpos.feed(1);
                escpos.writeLF("Firma: ______________");
                escpos.feed(1);
                // Literal (39 caracteres) en fuente B, que entra entera en los 58 mm (42 columnas);
                // en la A se partiria a mitad de palabra. Despues se vuelve al estilo base.
                escpos.writeLF(new Style().setJustification(EscPosConst.Justification.Center)
                        .setFontName(Style.FontName.Font_B), "Deposite este ticket firmado en la urna");
                escpos.setStyle(new Style());
                // Las impresoras sin cortador ignoran el cut y los tickets salen pegados: con mas de
                // uno, la linea marca por donde separarlos. Fuente B: 42 columnas justas en 58 mm.
                if (tickets.size() > 1) {
                    escpos.feed(2);
                    escpos.writeLF(new Style().setFontName(Style.FontName.Font_B), LINEA_CORTE_SORTEO);
                    escpos.setStyle(new Style());
                }
                escpos.feed(2);
                escpos.cut(EscPos.CutMode.FULL);
            }
            escpos.close();
            if (destino != null) buffer.writeTo(destino);
            else propio.close();
            return true;
        } catch (Exception e) {
            // La venta ya se guardo: que el papel no salga se informa con false, no reventando.
            log.error("No se pudo imprimir el ticket de sorteo", e);
            // La salida propia no se cierra: cerrarla imprimiria medio ticket. El vigia cancela el envio.
            return false;
        }
    }

    private static String sinTildes(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }

    /** Parte por palabras en renglones de hasta {@code ancho}; una palabra mas larga se corta. Sin tildes. */
    private static List<String> partirSorteo(String texto, int ancho) {
        List<String> res = new ArrayList<>();
        if (texto == null || texto.trim().isEmpty()) return res;
        StringBuilder linea = new StringBuilder();
        for (String palabra : sinTildes(texto).trim().split("\\s+")) {
            while (palabra.length() > ancho) {
                if (linea.length() > 0) { res.add(linea.toString()); linea.setLength(0); }
                res.add(palabra.substring(0, ancho));
                palabra = palabra.substring(ancho);
            }
            if (linea.length() > 0 && linea.length() + 1 + palabra.length() > ancho) {
                res.add(linea.toString());
                linea.setLength(0);
            }
            if (linea.length() > 0) linea.append(' ');
            linea.append(palabra);
        }
        if (linea.length() > 0) res.add(linea.toString());
        return res;
    }

//    public void printVueltoGasto(GastoDto gastoDto){
//        try {
//            printService = PrinterOutputStream.getPrintServiceByName("TICKET58");
//            if(printService!=null){
//                printerOutputStream  = new PrinterOutputStream(printService);
//                // creating the EscPosImage, need buffered image and algorithm.
//                DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
//                //Styles
//                Style center = new Style().setJustification(EscPosConst.Justification.Center);
//
//                QRCode qrCode = new QRCode();
//
//                BufferedImage imageBufferedImage = ImageIO.read(new File(imageService.storageDirectoryPath + "logo.png"));
//                imageBufferedImage = resize(imageBufferedImage, 200, 100);
//                RasterBitImageWrapper imageWrapper = new RasterBitImageWrapper();
//                EscPos escpos = new EscPos(printerOutputStream);
//                Bitonal algorithm = new BitonalThreshold();
//                EscPosImage escposImage = new EscPosImage(new CoffeeImageImpl(imageBufferedImage), algorithm);
//                imageWrapper.setJustification(EscPosConst.Justification.Center);
//                escpos.write(imageWrapper, escposImage);
//                escpos.writeLF(center.setBold(true), "SUC. CENTRO");
//                escpos.writeLF(center, "Salto del Guairá");
//                escpos.writeLF(center.setBold(true), "Gasto: "+ gastoDto.getId());
//                if(gastoDto.getUsuario().getPersona().getNombre().length() > 23){
//                    escpos.writeLF("Cajero: " + gastoDto.getUsuario().getPersona().getNombre().substring(0, 23));
//                } else {
//                    escpos.writeLF("Cajero: " + gastoDto.getUsuario().getPersona().getNombre());
//                }
//                escpos.writeLF("Fecha "+ gastoDto.getFecha().format(formatter));
//                escpos.writeLF(new Style().setBold(true) ,"Tipo "+ gastoDto.getTipoGasto().getId() +" - "+ gastoDto.getTipoGasto().getDescripcion().toUpperCase());
//                if(gastoDto.getObservacion()!=null){
//                    escpos.writeLF("Obs: " + gastoDto.getObservacion().toUpperCase());
//                }
//                escpos.writeLF("--------------------------------");
//                escpos.writeLF(center, "VALORES DE GASTO");
//                escpos.write("Guaranies G$: ");
//                String valorGsAper = NumberFormat.getNumberInstance(Locale.GERMAN).format((int) safeDouble(gastoDto.getRetiroGs()));
//                for (int i = 18; i > valorGsAper.length(); i--) {
//                    escpos.write(" ");
//                }
//                escpos.writeLF(valorGsAper);
//                escpos.write("Reales R$: ");
//                String valorRsAper = String.format("%.2f", safeDouble(gastoDto.getRetiroRs()));
//                for (int i = 21; i > valorRsAper.length(); i--) {
//                    escpos.write(" ");
//                }
//                escpos.writeLF(valorRsAper);
//                escpos.write("Dolares D$: ");
//                String valorDsAper = String.format("%.2f", safeDouble(gastoDto.getRetiroDs()));
//                for (int i = 20; i > valorDsAper.length(); i--) {
//                    escpos.write(" ");
//                }
//                escpos.writeLF(valorDsAper);
//                escpos.writeLF("--------------------------------");
//                escpos.feed(4);
//                escpos.writeLF(center, ".......................");
//                escpos.writeLF(center, "FIRMA RESPONSABLE");
//                if(gastoDto.getResponsable().getPersona().getNombre().length() > 23){
//                    escpos.writeLF(center, gastoDto.getResponsable().getPersona().getNombre().substring(0, 23));
//                } else {
//                    escpos.writeLF(center, gastoDto.getResponsable().getPersona().getNombre());
//                }
//                if(gastoDto.getAutorizadoPor()!=null){
//                    escpos.writeLF("--------------------------------");
//                    escpos.feed(4);
//                    escpos.writeLF(center, ".......................");
//                    escpos.writeLF(center, "AUTORIZACION");
//                    if(gastoDto.getAutorizadoPor().getPersona().getNombre().length() > 23){
//                        escpos.writeLF(center, gastoDto.getAutorizadoPor().getPersona().getNombre().substring(0, 23));
//                    } else {
//                        escpos.writeLF(center, gastoDto.getAutorizadoPor().getPersona().getNombre());
//                    }
//                }
//                escpos.feed(5);
//                escpos.close();
//                printerOutputStream.close();
//            }
//        } catch (IOException e) {
//            e.printStackTrace();
//        }
//    }

//    public Boolean printTicket58mmFactura(FacturaDto facturaDto, TimbradoDetalle timbradoDetalle, String printerName, String local) throws Exception {
//        Boolean ok = null;
//        PrintService selectedPrintService = printingService.getPrintService(printerName);
//
//        if (sucursal == null) {
//            sucursal = sucursalService.sucursalActual();
//        }
//
//        Double descuento = 0.0;
//        Double aumento = 0.0;
//        Double vueltoGs = 0.0;
//        Double vueltoRs = 0.0;
//        Double vueltoDs = 0.0;
//        Double pagadoGs = 0.0;
//        Double pagadoRs = 0.0;
//        Double pagadoDs = 0.0;
//
//        if (selectedPrintService != null) {
//            printerOutputStream = new PrinterOutputStream(selectedPrintService);
//            // creating the EscPosImage, need buffered image and algorithm.
//            //Styles
//            Style center = new Style().setJustification(EscPosConst.Justification.Center);
//            Style factura = new Style().setJustification(EscPosConst.Justification.Center).setFontSize(Style.FontSize._1, Style.FontSize._1);
//            QRCode qrCode = new QRCode();
//
//            BufferedImage imageBufferedImage = ImageIO.read(new File(imageService.storageDirectoryPath + "logo.png"));
//            imageBufferedImage = resize(imageBufferedImage, 200, 100);
//            RasterBitImageWrapper imageWrapper = new RasterBitImageWrapper();
//            EscPos escpos = null;
//            escpos = new EscPos(printerOutputStream);
//            Bitonal algorithm = new BitonalThreshold();
//            EscPosImage escposImage = new EscPosImage(new CoffeeImageImpl(imageBufferedImage), algorithm);
//            imageWrapper.setJustification(EscPosConst.Justification.Center);
//            escpos.write(imageWrapper, escposImage);
//            escpos.writeLF(factura, timbradoDetalle.getTimbrado().getRazonSocial());
//            escpos.writeLF(factura, "RUC: " + timbradoDetalle.getTimbrado().getRuc());
//            escpos.writeLF(factura, "Timbrado: " + timbradoDetalle.getTimbrado().getNumero());
//            escpos.writeLF(factura, "De " + timbradoDetalle.getTimbrado().getFechaInicio().format(shortDate) + " a " + timbradoDetalle.getTimbrado().getFechaFin().format(shortDate));
//            escpos.writeLF(factura, "Nro: " + sucursalService.sucursalActual().getCodigoEstablecimientoFactura() + "-" + timbradoDetalle.getPuntoExpedicion() + "-" + timbradoDetalle.getNumeroActual() + 1);
//
//            if (sucursal != null) {
//                escpos.writeLF(center, "Suc: " + sucursal.getNombre());
//                if (sucursal.getCiudad() != null) {
//                    escpos.writeLF(center, sucursal.getCiudad().getDescripcion());
//                    escpos.writeLF(center, sucursal.getDireccion());
//                }
//            }
//            if (local != null) {
//                escpos.writeLF(center, "Local: " + local);
//            }
//            if(facturaDto.getVenta()!=null) escpos.writeLF(center.setBold(true), "Venta: " + facturaDto.get);
//
//            if (venta.getUsuario().getPersona().getNombre().length() > 23) {
//                escpos.writeLF("Cajero: " + venta.getUsuario().getPersona().getNombre().substring(0, 23));
//
//            } else {
//                escpos.writeLF("Cajero: " + venta.getUsuario().getPersona().getNombre());
//            }
//
//            escpos.writeLF("Fecha: " + venta.getCreadoEn().format(formatter));
//            escpos.writeLF("--------------------------------");
//
//            if (venta.getCliente() != null) {
////            escpos.writeLF("Cliente: " + venta.getCliente().getPersona().getNombre());
////            escpos.writeLF("CI/RUC: " + venta.getCliente().getPersona().getDocumento());
////            escpos.writeLF("Dir: " + venta.getCliente().getPersona().getDireccion());
//            }
//            escpos.writeLF("Cliente: MARIO JOSE AYALA NUNEZ");
//            escpos.writeLF("CI/RUC: 4987849-7");
//            escpos.writeLF("Dir: ");
//            escpos.writeLF("--------------------------------");
//
//            escpos.writeLF("Producto");
//            escpos.writeLF("Cant  IVA   P.U              P.T");
//            escpos.writeLF("--------------------------------");
//            for (VentaItem vi : ventaItemList) {
//                String cantidad = vi.getCantidad().intValue() + " (" + vi.getPresentacion().getCantidad().intValue() + ") " + "10%";
//                escpos.writeLF(vi.getProducto().getDescripcion());
//                escpos.write(new Style().setBold(true), cantidad);
//                String valorUnitario = NumberFormat.getNumberInstance(Locale.GERMAN).format(vi.getPrecioVenta().getPrecio().intValue());
//                String valorTotal = String.valueOf(vi.getPrecioVenta().getPrecio().intValue() * vi.getCantidad().intValue());
//                for (int i = 14; i > cantidad.length(); i--) {
//                    escpos.write(" ");
//                }
//                escpos.write(valorUnitario);
//                for (int i = 16 - valorUnitario.length(); i > valorTotal.length(); i--) {
//                    escpos.write(" ");
//                }
//                escpos.writeLF(NumberFormat.getNumberInstance(Locale.GERMAN).format(vi.getPrecioVenta().getPrecio().intValue() * vi.getCantidad().intValue()));
//            }
//            escpos.writeLF("--------------------------------");
//            escpos.write("Total Gs: ");
//            String valorGs = NumberFormat.getNumberInstance(Locale.GERMAN).format(venta.getTotalGs().intValue());
//            for (int i = 22; i > valorGs.length(); i--) {
//                escpos.write(" ");
//            }
//            escpos.writeLF(new Style().setBold(true).setFontSize(Style.FontSize._0, Style.FontSize._0), valorGs);
//            escpos.write("Total Rs: ");
//            String valorRs = String.format("%.2f", venta.getTotalRs());
//            for (int i = 22; i > valorGs.length(); i--) {
//                escpos.write(" ");
//            }
//            escpos.writeLF(valorRs);
//            escpos.write("Total Ds: ");
////      String valorDs = NumberFormat.getNumberInstance(new Locale("sk", "SK")).format(venta.getTotalDs());
//            String valorDs = String.format("%.2f", venta.getTotalDs());
//            for (int i = 22; i > valorGs.length(); i--) {
//                escpos.write(" ");
//            }
//            escpos.writeLF(valorDs);
//            escpos.writeLF("--------------------------------");
//            escpos.write("Gravadas 10%:");
//            for (int i = 19; i > valorGs.length(); i--) {
//                escpos.write(" ");
//            }
//            escpos.writeLF(valorGs);
//            escpos.write("Gravadas 5%: ");
//            for (int i = 19; i > 1; i--) {
//                escpos.write(" ");
//            }
//            escpos.writeLF("0");
//            escpos.write("Exentas:     ");
//            for (int i = 19; i > 1; i--) {
//                escpos.write(" ");
//            }
//            escpos.writeLF("0");
//            escpos.writeLF("--------Liquidación IVA---------");
//            escpos.write("Gravadas 10%:");
//            Double iva10 = venta.getTotalGs() / 11;
//            String iva10s = NumberFormat.getNumberInstance(Locale.GERMAN).format(iva10.intValue());
//            for (int i = 19; i > iva10s.length(); i--) {
//                escpos.write(" ");
//            }
//            escpos.writeLF(iva10s);
//            escpos.write("Gravadas 5%: ");
//            for (int i = 19; i > 1; i--) {
//                escpos.write(" ");
//            }
//            escpos.writeLF("0");
//            escpos.write("Total IVA:   ");
//            for (int i = 19; i > iva10s.length(); i--) {
//                escpos.write(" ");
//            }
//            escpos.writeLF(iva10s);
//            escpos.writeLF("--------------------------------");
//            if (sucursal != null && sucursal.getNroDelivery() != null) {
//                escpos.write(center, "Delivery? Escaneá el código qr o escribinos al ");
//                escpos.writeLF(center, sucursal.getNroDelivery());
//            }
//            if (sucursal.getNroDelivery() != null) {
//                escpos.write(qrCode.setSize(5).setJustification(EscPosConst.Justification.Center), "wa.me/" + sucursal.getNroDelivery());
//            }
//            escpos.feed(1);
//            escpos.writeLF(center.setBold(true), "GRACIAS POR LA PREFERENCIA");
////            escpos.writeLF("--------------------------------");
////            escpos.write( "Conservar este papel ");
//            escpos.feed(5);
//
//            try {
//                escpos.close();
//                printerOutputStream.close();
//                ok = true;
//            } catch (IOException ioe) {
//                ioe.printStackTrace();
//                ok = false;
//            }
//        }
//        return ok;
//    }

    public String imprimirMarcaciones(List<Marcacion> marcacionList, String fechaInicio, String fechaFin,
            Usuario usuario) {
        try {
            List<MarcacionItemDto> marcacionItemDtoList = new ArrayList<>();
            for (Marcacion marcacion : marcacionList) {
                MarcacionItemDto dto = new MarcacionItemDto();
                dto.setId(marcacion.getId());
                String nickname = marcacion.getUsuario() != null && marcacion.getUsuario().getNickname() != null
                        ? marcacion.getUsuario().getNickname()
                        : "";
                dto.setUsuario(nickname);

                dto.setSucursalEntrada(marcacion.getSucursalEntrada() != null
                        ? marcacion.getSucursalEntrada().getNombre()
                        : "");
                dto.setFechaEntrada(marcacion.getFechaEntrada() != null
                        ? DateUtils.toString(marcacion.getFechaEntrada())
                        : "");
                dto.setSucursalSalida(marcacion.getSucursalSalida() != null
                        ? marcacion.getSucursalSalida().getNombre()
                        : null);
                dto.setFechaSalida(marcacion.getFechaSalida() != null
                        ? DateUtils.toString(marcacion.getFechaSalida())
                        : null);
                marcacionItemDtoList.add(dto);
            }

            ClassPathResource resource = new ClassPathResource("reports/marcaciones.jrxml");
            InputStream inputStream = resource.getInputStream();
            JasperReport jasperReport = JasperCompileManager.compileReport(inputStream);
            JRBeanCollectionDataSource dataSource = new JRBeanCollectionDataSource(marcacionItemDtoList);
            Map<String, Object> parameters = new HashMap<>();
            parameters.put("fechaInicio", fechaInicio != null ? fechaInicio : "");
            parameters.put("fechaFin", fechaFin != null ? fechaFin : "");
            parameters.put("fechaReporte", DateUtils.toString(LocalDateTime.now()));
            parameters.put("usuario",
                    usuario != null && usuario.getPersona() != null ? usuario.getPersona().getNombre() : "");
            parameters.put("logo", imageService.storageDirectoryPath + File.separator + "logo.png");
            JasperPrint jasperPrint1 = JasperFillManager.fillReport(jasperReport, parameters, dataSource);
            byte[] pdfBytes = JasperExportManager.exportReportToPdf(jasperPrint1);
            String base64String = java.util.Base64.getEncoder().encodeToString(pdfBytes);
            return base64String;
        } catch (FileNotFoundException e) {
            e.printStackTrace();
            return null;
        } catch (JRException e) {
            e.printStackTrace();
            return null;
        } catch (IOException e) {
            e.printStackTrace();
            return null;
        }
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class MarcacionItemDto {
        private Long id;
        private String usuario;
        private String sucursalEntrada;
        private String fechaEntrada;
        private String sucursalSalida;
        private String fechaSalida;
    }
}
