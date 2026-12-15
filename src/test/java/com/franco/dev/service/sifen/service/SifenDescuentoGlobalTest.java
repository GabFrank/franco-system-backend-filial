package com.franco.dev.service.sifen.service;

import com.franco.dev.domain.financiero.FacturaLegal;
import com.franco.dev.domain.financiero.FacturaLegalItem;
import com.roshka.sifen.core.SifenConfig;
import com.roshka.sifen.core.beans.DocumentoElectronico;
import com.roshka.sifen.core.fields.request.de.TgCamItem;
import com.roshka.sifen.core.fields.request.de.TgTotSub;
import com.roshka.sifen.core.types.TTiDE;
import com.roshka.sifen.internal.ctx.GenerationCtx;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import javax.xml.soap.MessageFactory;
import javax.xml.soap.SOAPElement;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SIFEN recalcula el descuento global de cada item como {@code dPUniProSer * dPorcDescTotal / 100} y
 * rechaza con 1862 si no coincide con {@code dDescGloItem} (#307: 1251 rechazos de bodega en 20 dias).
 * Cada caso arma el DE como al facturar y calcula los totales con la libreria real, como al generar el
 * XML, para afirmar sobre lo que recibe SIFEN.
 */
class SifenDescuentoGlobalTest {

    private static final BigDecimal CIEN = BigDecimal.valueOf(100);

    /** Factura real de bodega rechazada con 1862: con cantidad 8 la libreria frc.15 daba mal el porcentaje. */
    @Test
    void facturaBudweiserConCantidadMayorAUno() throws Exception {
        TgTotSub tot = sifenRecalcula(factura(161.0),
                item("BUDWEISER 66 LATA 269 ML", 8f, 5000.0),
                item("HIELO CHICO", 1f, 3000.0),
                item("ELMA CHIPS STIKSY 76 G", 1f, 7500.0),
                item("FREEGELLS GUM MENTA VERDE 8G", 2f, 2000.0));

        assertEquals(0, new BigDecimal("0.30").compareTo(tot.getdPorcDescTotal()));
    }

    /** Precios altos: el porcentaje con 2 decimales no da el descuento exacto y se redondea hacia arriba. */
    @Test
    void itemsCarosNoDejanElDescuentoPorDebajoDelDeLaFactura() throws Exception {
        TgTotSub tot = sifenRecalcula(factura(1234.0),
                item("WHISKY", 3f, 123457.0),
                item("VINO", 1f, 99999.0));

        assertTrue(tot.getdDescTotal().compareTo(BigDecimal.valueOf(1234)) >= 0, tot.getdDescTotal().toString());
    }

    /** Total chico, varios items y un pesable: el redondeo de dTotOpeItem pesa mas sobre el porcentaje. */
    @Test
    void totalChicoConPesable() throws Exception {
        sifenRecalcula(factura(37.0),
                item("PAN", 1f, 500.0),
                item("QUESO", 0.75f, 3333.0),
                item("CHICLE", 3f, 100.0));
    }

    @Test
    void cantidadUnoConVariosItems() throws Exception {
        sifenRecalcula(factura(3000.0),
                item("A", 1f, 12500.0),
                item("B", 1f, 7300.0),
                item("C", 1f, 45900.0));
    }

    /** El descuento esta en guaranies y los precios van en dolares: el porcentaje es el mismo. */
    @Test
    void enDolares() throws Exception {
        FacturaLegal f = factura(5000.0);
        f.setMonedaExtranjera("USD");
        f.setTipoCambio(7300.0);

        TgTotSub tot = sifenRecalcula(f, item("A", 2f, 73000.0), item("B", 1f, 14600.0));

        assertEquals(0, new BigDecimal("3.12").compareTo(tot.getdPorcDescTotal()));
    }

    @Test
    void sinDescuentoNoMandaDescuentoGlobal() throws Exception {
        DocumentoElectronico de = armar(factura(0.0), item("A", 2f, 5000.0));

        assertNull(de.getgDtipDE().getgCamItemList().get(0).getgValorItem().getgValorRestaItem().getdDescGloItem());
    }

    /** Descuento del 100 % con un pesable: el bruto del DE (cantidad a 3 decimales) queda apenas por debajo. */
    @Test
    void descuentoDeTodoElTotalConRedondeoSeTopeaEnCien() {
        // 0,7504 kg sale como 0,750: bruto 2499,75 contra un descuento de 2500 (100,01 %)
        DocumentoElectronico de = armar(factura(2500.0), item("QUESO", 0.7504f, 3333.0));

        TgCamItem it = de.getgDtipDE().getgCamItemList().get(0);
        assertEquals(0, it.getgValorItem().getdPUniProSer().compareTo(it.getgValorItem().getgValorRestaItem().getdDescGloItem()));
    }

    /** La API REST no topea el descuento: con dTotOpeItem negativo SIFEN rechaza con 0160. */
    @Test
    void descuentoMayorAlTotalNoArmaElDE() {
        assertThrows(IllegalArgumentException.class, () -> armar(factura(10100.0), item("A", 2f, 5000.0)));
    }

    private static TgTotSub sifenRecalcula(FacturaLegal factura, FacturaLegalItem... items) throws Exception {
        DocumentoElectronico de = armar(factura, items);
        List<TgCamItem> camItems = de.getgDtipDE().getgCamItemList();
        TgTotSub tot = totales(de, camItems);

        for (TgCamItem it : camItems) {
            BigDecimal informado = it.getgValorItem().getgValorRestaItem().getdDescGloItem();
            BigDecimal esperado = it.getgValorItem().getdPUniProSer().multiply(tot.getdPorcDescTotal()).divide(CIEN);
            assertTrue(informado.subtract(esperado).abs().compareTo(new BigDecimal("0.0001")) < 0,
                    "item " + it.getdDesProSer() + ": informado " + informado + ", SIFEN calcula " + esperado);
        }
        BigDecimal descuentoEnMoneda = BigDecimal.valueOf(factura.getDescuento());
        if (factura.getTipoCambio() != null) {
            descuentoEnMoneda = descuentoEnMoneda.divide(BigDecimal.valueOf(factura.getTipoCambio()), 4, BigDecimal.ROUND_HALF_UP);
        }
        assertTrue(tot.getdDescTotal().compareTo(descuentoEnMoneda) >= 0,
                "el descuento declarado " + tot.getdDescTotal() + " no puede ser menor al de la factura " + descuentoEnMoneda);
        return tot;
    }

    private static DocumentoElectronico armar(FacturaLegal factura, FacturaLegalItem... items) {
        SifenService service = new SifenService(null, null, null, null, null, null, null, null, new SifenConfig());
        return ReflectionTestUtils.invokeMethod(service, "generarDEDesdeFacturaDatosReales", factura, Arrays.asList(items));
    }

    /** Lo que hace DocumentoElectronico.generarXml con los items y los totales, sin firmar. */
    private static TgTotSub totales(DocumentoElectronico de, List<TgCamItem> items) throws Exception {
        SOAPElement raiz = MessageFactory.newInstance().createMessage().getSOAPBody().addChildElement("DE");
        GenerationCtx ctx = GenerationCtx.getDefaultFromConfig(new SifenConfig());
        for (TgCamItem item : items) {
            SOAPElement el = raiz.addChildElement("gCamItem");
            item.getgValorItem().setupSOAPElements(el, TTiDE.FACTURA_ELECTRONICA, de.getgDatGralOpe().getgOpeCom().getdCondTiCam(),
                    de.getgDatGralOpe().getgOpeCom().getiTImp(), item.getdCantProSer(), de.getgDatGralOpe().getgOpeCom().getcMoneOpe());
            item.getgCamIVA().setupSOAPElements(ctx, el, de.getgDatGralOpe().getgOpeCom().getcMoneOpe(),
                    item.getgValorItem().getgValorRestaItem().getdTotOpeItem());
        }
        TgTotSub tot = new TgTotSub();
        tot.setupSOAPElements(raiz, TTiDE.FACTURA_ELECTRONICA, de.getgDtipDE(), de.getgDatGralOpe().getgOpeCom());
        return tot;
    }

    private static FacturaLegal factura(double descuento) {
        FacturaLegal f = FacturaElectronicaDePrueba.factura();
        f.setDescuento(descuento);
        return f;
    }

    private static FacturaLegalItem item(String descripcion, float cantidad, double precio) {
        return FacturaElectronicaDePrueba.item(descripcion, cantidad, precio);
    }
}
