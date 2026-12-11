package com.cabex.backend.mail;

import com.cabex.backend.configuration.service.ConfigurationKeys;
import com.cabex.backend.configuration.service.ConfigurationService;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Signature automatique ajoutée à tous les e-mails envoyés : configurée dans
 * l'administration, absente ou vide → aucun ajout.
 */
@ExtendWith(MockitoExtension.class)
class MailServiceTest {

    @Mock
    private ObjectProvider<JavaMailSender> mailSenderProvider;
    @Mock
    private JavaMailSender mailSender;
    @Mock
    private ConfigurationService configurationService;

    private MailService mailService;
    private MimeMessage message;

    @BeforeEach
    void setUp() {
        mailService = new MailService(mailSenderProvider, configurationService);
        ReflectionTestUtils.setField(mailService, "enabled", true);
        ReflectionTestUtils.setField(mailService, "from", "no-reply@cabex.mg");
        ReflectionTestUtils.setField(mailService, "fromName", "CABEX");
        message = new MimeMessage(Session.getInstance(new Properties()));
    }

    /** Envoie un e-mail client et retourne le corps HTML réellement transmis. */
    private String corpsEnvoye() throws Exception {
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);
        when(mailSender.createMimeMessage()).thenReturn(message);

        mailService.envoyerDocumentsClient("client@cabex.mg", List.of(), "Sujet",
                "<p>Bonjour</p>", List.of());

        verify(mailSender).send(message);
        return texteDuMessage();
    }

    /** Extrait le premier contenu texte, en parcourant les multiparts imbriqués. */
    private String texteDuMessage() throws Exception {
        return premierTexte((MimeMultipart) message.getContent());
    }

    private String premierTexte(MimeMultipart multipart) throws Exception {
        for (int i = 0; i < multipart.getCount(); i++) {
            Object contenu = multipart.getBodyPart(i).getContent();
            if (contenu instanceof String texte) {
                return texte;
            }
            if (contenu instanceof MimeMultipart sousPartie) {
                String texte = premierTexte(sousPartie);
                if (texte != null) {
                    return texte;
                }
            }
        }
        return null;
    }

    @Test
    void signatureAjouteeAuCorps() throws Exception {
        when(configurationService.lireValeur(ConfigurationKeys.SIGNATURE_EMAIL, ""))
                .thenReturn("<p><strong>RAZAKARIVONY</strong></p>");

        String corps = corpsEnvoye();

        assertTrue(corps.contains("<p>Bonjour</p>"));
        assertTrue(corps.contains("<strong>RAZAKARIVONY</strong>"));
    }

    @Test
    void sansSignatureLeCorpsResteInchange() throws Exception {
        when(configurationService.lireValeur(ConfigurationKeys.SIGNATURE_EMAIL, ""))
                .thenReturn("  ");

        assertEquals("<p>Bonjour</p>", corpsEnvoye());
    }

    @Test
    void signatureAjouteeAuMotDePasseTemporaire() throws Exception {
        when(configurationService.lireValeur(ConfigurationKeys.SIGNATURE_EMAIL, ""))
                .thenReturn("<p>Signature</p>");
        when(mailSenderProvider.getIfAvailable()).thenReturn(mailSender);
        when(mailSender.createMimeMessage()).thenReturn(message);

        mailService.envoyerMotDePasseTemporaire("user@cabex.mg", "Feno", "Temp123", 30);

        verify(mailSender).send(message);
        String corps = texteDuMessage();
        assertTrue(corps.contains("mot de passe temporaire"));
        assertTrue(corps.contains("<p>Signature</p>"));
    }
}
