package com.web2.github;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Cifra o token OAuth do GitHub antes de gravar no banco (AES-256-GCM).
 * A chave é derivada do JWT_SECRET: quem tem acesso ao banco, mas não ao
 * segredo da aplicação, não consegue recuperar o token.
 * Registrado como bean em GitHubConfig (a chave vem do app.jwt.secret).
 */
public class CriptografiaToken {

    private static final String PREFIXO_CHAVE = "diagramcode:github-token:";
    private static final int TAMANHO_IV = 12;
    private static final int BITS_TAG = 128;

    private final SecretKeySpec chave;
    private final SecureRandom aleatorio = new SecureRandom();

    public CriptografiaToken(String segredoJwt) {
        try {
            byte[] derivada = MessageDigest.getInstance("SHA-256")
                    .digest((PREFIXO_CHAVE + segredoJwt).getBytes(StandardCharsets.UTF_8));
            this.chave = new SecretKeySpec(derivada, "AES");
        } catch (Exception e) {
            throw new IllegalStateException("Não foi possível derivar a chave de cifragem", e);
        }
    }

    public String cifrar(String texto) {
        try {
            byte[] iv = new byte[TAMANHO_IV];
            aleatorio.nextBytes(iv);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, chave, new GCMParameterSpec(BITS_TAG, iv));

            byte[] cifrado = cipher.doFinal(texto.getBytes(StandardCharsets.UTF_8));

            // formato: base64(iv) + ":" + base64(cifrado+tag)
            return Base64.getEncoder().encodeToString(iv) + ":"
                    + Base64.getEncoder().encodeToString(cifrado);
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao cifrar token do GitHub", e);
        }
    }

    public String decifrar(String textoCifrado) {
        try {
            String[] partes = textoCifrado.split(":");
            if (partes.length != 2) {
                throw new IllegalArgumentException("Formato inválido");
            }

            byte[] iv = Base64.getDecoder().decode(partes[0]);
            byte[] cifrado = Base64.getDecoder().decode(partes[1]);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, chave, new GCMParameterSpec(BITS_TAG, iv));

            return new String(cipher.doFinal(cifrado), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao decifrar token do GitHub", e);
        }
    }
}
