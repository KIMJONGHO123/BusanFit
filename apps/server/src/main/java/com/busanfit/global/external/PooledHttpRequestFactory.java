package com.busanfit.global.external;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;

/**
 * 외부 API RestClient용 요청 팩토리.
 *
 * <p>JDK HttpURLConnection(SimpleClientHttpRequestFactory)은 호스트당 유휴 연결을 5개까지만 재사용해서,
 * 진단 병렬화 후 동시 외부 호출이 많아지면 매 호출 새 TCP 연결을 만들고 닫아 로컬 포트가 고갈되었다(TASK-025).
 * Java 21 HttpClient는 연결 풀로 keep-alive 연결을 재사용한다. 새 의존성은 없다.
 *
 * <p>HTTP/1.1로 고정해 이전 구현과 프로토콜을 같게 두고, 연결 재사용만 바꾼다.
 */
public final class PooledHttpRequestFactory {
    private PooledHttpRequestFactory() {
    }

    public static ClientHttpRequestFactory create(Duration timeout) {
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(timeout)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(timeout);
        return factory;
    }
}
