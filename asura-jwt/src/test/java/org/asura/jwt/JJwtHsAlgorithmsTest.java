package org.asura.jwt;

import org.asura.jwt.constant.JwtConst;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import java.util.Base64;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.util.HashMap;
import java.util.Map;

public class JJwtHsAlgorithmsTest {
    private SecretKey getSecretKey() {
        byte[] encodedKey = Base64.getDecoder().decode(JwtConst.JWT_SECRET);
        return new SecretKeySpec(encodedKey, "HmacSHA256");
    }

    @Test
    public void creatJWS() {
        Map<String, Object> header = new HashMap<>();
        header.put("kid", "myKeyId");

        Claims claims = Jwts.claims().build();
        claims.put("hello", "world");

        String jwsString = Jwts.builder()
                .setHeader(header)
                .setClaims(claims)
                .signWith(getSecretKey())
                .compact();
        System.out.println("jwsString: " + jwsString);

        try {
            Jws<Claims> jws = Jwts.parser()
                    .setSigningKey(getSecretKey())
                    .build()
                    .parseSignedClaims(jwsString);
            System.out.println("jws: " + jws);
        } catch (JwtException ex) {
            ex.printStackTrace();
        }
    }

    @Test
    public void readJWS() {
        try {
            String jwsString = "eyJraWQiOiJteUtleUlkIiwiYWxnIjoiSFMzODQifQ.eyJoZWxsbyI6IndvcmxkIn0.Co0FONm1CaCcd9uAT3ExmXc54feiAf1-DLuTRdG_RdCSJDld1PAYdKcdxvEiZJp3";

            Jws<Claims> jws = Jwts.parser()
                    .setSigningKey(getSecretKey())
                    .build()
                    .parseSignedClaims(jwsString);
            System.out.println("jws: " + jws);
        } catch (JwtException ex) {
            ex.printStackTrace();
        }
    }
}
