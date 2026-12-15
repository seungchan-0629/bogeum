package com.bogeum.config.s3;

import java.net.URI;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

// spring.cloud.aws.s3.enabled=true일 때만 만든다. (test 프로필은 S3 설정이 없어 생성하지 않는다)
@Configuration
@ConditionalOnProperty(name = "spring.cloud.aws.s3.enabled", havingValue = "true")
public class S3Config {
	// .env 값은 OS 환경 변수가 아니라서 SDK가 자동으로 찾지 못한다. yml 값을 직접 넘긴다.
	@Value("${spring.cloud.aws.credentials.access-key}")
	private String accessKey;

	@Value("${spring.cloud.aws.credentials.secret-key}")
	private String secretKey;

	@Value("${spring.cloud.aws.region.static}")
	private String region;

	// 값이 있으면 S3 호환 저장소(Oracle Object Storage) 주소로 보낸다. 비어 있으면 AWS S3를 쓴다.
	@Value("${spring.cloud.aws.s3.endpoint:}")
	private String endpoint;

	// S3 접근용 인증 정보
	@Bean
	public AwsBasicCredentials awsCredentials() {
		return AwsBasicCredentials.create(accessKey, secretKey);
	}

	// 파일 업로드·삭제
	@Bean
	public S3Client s3Client() {
		S3ClientBuilder builder = S3Client.builder()
			.region(Region.of(region))
			.credentialsProvider(StaticCredentialsProvider.create(awsCredentials()));
		if (!endpoint.isBlank()) {
			// Oracle은 "주소/버킷" 형식만 받고, SDK가 기본으로 붙이는 체크섬을 거절할 수 있어 필요할 때만 보낸다
			builder.endpointOverride(URI.create(endpoint))
				.forcePathStyle(true)
				.requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
				.responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED);
		}
		return builder.build();
	}

	// Presigned URL(유효시간이 있는 임시 주소) 발급
	@Bean
	public S3Presigner s3Presigner() {
		S3Presigner.Builder builder = S3Presigner.builder()
			.region(Region.of(region))
			.credentialsProvider(StaticCredentialsProvider.create(awsCredentials()));
		if (!endpoint.isBlank()) {
			// 업로드와 같은 주소 형식이어야 발급한 주소로 사진이 열린다
			builder.endpointOverride(URI.create(endpoint))
				.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build());
		}
		return builder.build();
	}
}
