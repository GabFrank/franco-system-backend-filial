package com.franco.dev.service.sifen.service;

import com.franco.dev.domain.financiero.FacturaLegal;
import com.franco.dev.domain.financiero.FacturaLegalItem;
import com.franco.dev.domain.general.Pais;
import com.franco.dev.domain.personas.Cliente;
import com.franco.dev.domain.personas.Persona;
import com.roshka.sifen.core.SifenConfig;
import com.roshka.sifen.core.beans.DocumentoElectronico;
import com.roshka.sifen.core.beans.EventosDE;
import com.roshka.sifen.core.fields.request.event.TgGroupTiEvt;
import com.roshka.sifen.core.fields.request.event.TrGeVeCan;
import com.roshka.sifen.core.fields.request.event.TrGesEve;
import com.roshka.sifen.internal.ctx.GenerationCtx;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import javax.xml.soap.MessageFactory;
import javax.xml.soap.SOAPConstants;
import javax.xml.soap.SOAPElement;
import javax.xml.soap.SOAPMessage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.time.LocalDateTime;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Genera y firma el XML del DE con la libreria real, como crearDocumentoElectronico al guardar una
 * venta. Con saaj-impl 1.5.3 (la que trae Spring Boot 2.7) setIdAttributeNode tira NOT_FOUND_ERR y
 * no se puede facturar: paso en la 5.5.1. Los demas tests de SIFEN reemplazan
 * crearDocumentoElectronico, asi que ninguno llegaba a generarXml.
 */
class SifenGenerarXmlTest {

    private static final String CLAVE = "prueba";

    @TempDir
    Path dir;

    private SifenConfig config() throws Exception {
        SifenConfig config = new SifenConfig();
        config.setUsarCertificadoCliente(true);
        config.setTipoCertificadoCliente(SifenConfig.TipoCertificadoCliente.PFX);
        config.setCertificadoCliente(certificadoDescartable());
        config.setContrasenaCertificadoCliente(CLAVE);
        return config;
    }

    /** Cancelacion, inutilizacion y conformidad pasan por el mismo setIdAttributeNode (TrGesEve). */
    @Test
    void armaYFirmaUnEventoDeCancelacion() throws Exception {
        TrGeVeCan cancelacion = new TrGeVeCan();
        cancelacion.setId("01800000000000000000000000000000000000000000");
        cancelacion.setmOtEve("Prueba de cancelacion");
        TgGroupTiEvt tipo = new TgGroupTiEvt();
        tipo.setrGeVeCan(cancelacion);
        TrGesEve gestion = new TrGesEve();
        gestion.setId("1");
        gestion.setdFecFirma(LocalDateTime.now());
        gestion.setgGroupTiEvt(tipo);
        EventosDE eventos = new EventosDE();
        eventos.setrGesEveList(Collections.singletonList(gestion));

        SOAPMessage msg = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL).createMessage();
        SOAPElement raiz = msg.getSOAPBody().addChildElement("rEnviEventoDe", "", "http://ekuatia.set.gov.py/sifen/xsd");
        eventos.setupSOAPElements(raiz, config());

        ByteArrayOutputStream xml = new ByteArrayOutputStream();
        msg.writeTo(xml);
        assertTrue(xml.toString("UTF-8").contains("SignatureValue"), xml.toString("UTF-8"));
    }

    @Test
    void generaYFirmaElXmlDelDE() throws Exception {
        SifenConfig config = config();
        SifenService service = new SifenService(null, null, null, null, null, null, null, null, config);
        List<FacturaLegalItem> items =
                Collections.singletonList(FacturaElectronicaDePrueba.item("ITEM", 1f, 11000.0));

        DocumentoElectronico de = ReflectionTestUtils.invokeMethod(service,
                "generarDEDesdeFacturaDatosReales", FacturaElectronicaDePrueba.factura(), items);
        String xml = de.generarXml(GenerationCtx.getDefaultFromConfig(config));

        assertTrue(xml.contains("Id=\"" + de.obtenerCDC() + "\""), xml);
        assertTrue(xml.contains("SignatureValue"), xml);
    }

    /** A crédito no va el pago contado por el total (1552, #311): solo gPagCred con el plazo. */
    @Test
    void unaFacturaACreditoNoLlevaPagoContado() throws Exception {
        SifenConfig config = config();
        SifenService service = new SifenService(null, null, null, null, null, null, null, null, config);
        FacturaLegal factura = FacturaElectronicaDePrueba.factura();
        factura.setCredito(true);
        List<FacturaLegalItem> items =
                Collections.singletonList(FacturaElectronicaDePrueba.item("ITEM", 1f, 11000.0));

        DocumentoElectronico de = ReflectionTestUtils.invokeMethod(service,
                "generarDEDesdeFacturaDatosReales", factura, items);
        String xml = de.generarXml(GenerationCtx.getDefaultFromConfig(config));
        String gCamCond = xml.substring(xml.indexOf("<gCamCond>"), xml.indexOf("</gCamCond>"));

        assertTrue(gCamCond.contains("<iCondOpe>2</iCondOpe>"), gCamCond);
        assertFalse(gCamCond.contains("<gPaConEIni>"), gCamCond);
        assertTrue(gCamCond.contains("<dPlazoCre>30 días</dPlazoCre>"), gCamCond);
    }

    @Test
    void unaFacturaAlContadoSigueConElPagoEnEfectivo() throws Exception {
        SifenConfig config = config();
        SifenService service = new SifenService(null, null, null, null, null, null, null, null, config);
        List<FacturaLegalItem> items =
                Collections.singletonList(FacturaElectronicaDePrueba.item("ITEM", 1f, 11000.0));

        DocumentoElectronico de = ReflectionTestUtils.invokeMethod(service,
                "generarDEDesdeFacturaDatosReales", FacturaElectronicaDePrueba.factura(), items);
        String xml = de.generarXml(GenerationCtx.getDefaultFromConfig(config));
        String gCamCond = xml.substring(xml.indexOf("<gCamCond>"), xml.indexOf("</gCamCond>"));

        assertTrue(gCamCond.contains("<iCondOpe>1</iCondOpe>"), gCamCond);
        assertTrue(gCamCond.contains("<gPaConEIni><iTiPago>1</iTiPago>"), gCamCond);
    }

    /**
     * Receptor extranjero (#134): B2F con su pais, cedula extranjera y direccion. Antes salia
     * iTipIDRec=9 con dDTipIDRec "Otro" (la libreria pone la descripcion del enum), que SIFEN rechaza.
     */
    @Test
    void generaElReceptorDeUnExtranjeroComoB2f() throws Exception {
        SifenConfig config = config();
        SifenService service = new SifenService(null, null, null, null, null, null, null, null, config);
        Pais brasil = new Pais();
        brasil.setCodigo("BR");
        brasil.setDescripcion("Brasil");
        Persona persona = new Persona();
        persona.setNombre("JOAO SILVA");
        persona.setDocumento("12345678901");
        persona.setPais(brasil);
        Cliente cliente = new Cliente();
        cliente.setPersona(persona);
        cliente.setTributa(true);
        FacturaLegal factura = FacturaElectronicaDePrueba.factura();
        factura.setCliente(cliente);
        List<FacturaLegalItem> items =
                Collections.singletonList(FacturaElectronicaDePrueba.item("ITEM", 1f, 11000.0));

        DocumentoElectronico de = ReflectionTestUtils.invokeMethod(service,
                "generarDEDesdeFacturaDatosReales", factura, items);
        String xml = de.generarXml(GenerationCtx.getDefaultFromConfig(config));
        String gDatRec = xml.substring(xml.indexOf("<gDatRec>"), xml.indexOf("</gDatRec>"));

        assertTrue(gDatRec.contains("<iNatRec>2</iNatRec>"), gDatRec);
        assertTrue(gDatRec.contains("<iTiOpe>4</iTiOpe>"), gDatRec);
        assertTrue(gDatRec.contains("<cPaisRec>BRA</cPaisRec>"), gDatRec);
        assertTrue(gDatRec.contains("<dDesPaisRe>Brasil</dDesPaisRe>"), gDatRec);
        assertTrue(gDatRec.contains("<iTipIDRec>3</iTipIDRec>"), gDatRec);
        assertTrue(gDatRec.contains("<dDTipIDRec>Cédula extranjera</dDTipIDRec>"), gDatRec);
        assertTrue(gDatRec.contains("<dNumIDRec>12345678901</dNumIDRec>"), gDatRec);
        assertTrue(gDatRec.contains("<dDirRec>Brasil</dDirRec>"), gDatRec);
        assertTrue(gDatRec.contains("<dNumCasRec>0</dNumCasRec>"), gDatRec);
        assertFalse(gDatRec.contains("cDepRec"), gDatRec);
        assertFalse(gDatRec.contains("dRucRec"), gDatRec);
    }

    /** Autofirmado, solo para firmar en el test: lo crea keytool del JDK que corre los tests. */
    private String certificadoDescartable() throws Exception {
        File pfx = dir.resolve("prueba.pfx").toFile();
        String keytool = Paths.get(System.getProperty("java.home"), "bin", "keytool").toString();
        Process p = new ProcessBuilder(keytool, "-genkeypair", "-alias", "prueba", "-keyalg", "RSA",
                "-keysize", "2048", "-validity", "1", "-dname", "CN=prueba", "-storetype", "PKCS12",
                "-keystore", pfx.getPath(), "-storepass", CLAVE, "-keypass", CLAVE)
                .redirectErrorStream(true).start();
        assertEquals(0, p.waitFor(), "keytool");
        return pfx.getPath();
    }
}
