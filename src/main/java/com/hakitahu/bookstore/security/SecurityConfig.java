package com.hakitahu.bookstore.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

	private final JwtAuthenticationFilter jwtAuthFilter;
	private final CustomOAuth2UserService customOAuth2UserService;
	private final OAuth2SuccessHandler oAuth2SuccessHandler;

	public SecurityConfig(JwtAuthenticationFilter jwtAuthFilter, CustomOAuth2UserService customOAuth2UserService,
			OAuth2SuccessHandler oAuth2SuccessHandler) {
		this.jwtAuthFilter = jwtAuthFilter;
		this.customOAuth2UserService = customOAuth2UserService;
		this.oAuth2SuccessHandler = oAuth2SuccessHandler;
	}

	@Bean
	public AuthenticationManager authenticationManager(AuthenticationConfiguration authConfig) throws Exception {
		return authConfig.getAuthenticationManager();
	}

	@Bean
	public PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

	@Bean
	public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
		http.cors(cors -> cors.configurationSource(corsConfigurationSource()))
				.csrf(csrf -> csrf.disable())
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(auth -> auth
						.requestMatchers("/error").permitAll()
						.requestMatchers("/api/auth/**").permitAll()
						.requestMatchers("/oauth2/**").permitAll()
						.requestMatchers(org.springframework.http.HttpMethod.GET, "/api/categories/**").permitAll()
						.requestMatchers("/api/categories", "/api/categories/**").hasAuthority("admin")
						.requestMatchers(org.springframework.http.HttpMethod.GET, "/api/books", "/api/books/**")
						.permitAll()
						.requestMatchers("/api/books", "/api/books/**").hasAnyAuthority("admin")
						.requestMatchers("/uploads/**").permitAll()
						.requestMatchers("/api/upload", "/api/upload/**")
						.authenticated()
						.requestMatchers("/api/users", "/api/users/**")
						.hasAnyAuthority("admin", "ROLE_admin", "ADMIN", "ROLE_ADMIN")
						.requestMatchers(HttpMethod.GET, "/api/vouchers/active").permitAll()
						.requestMatchers("/api/vouchers", "/api/vouchers/**")
						.hasAnyAuthority("admin", "ROLE_admin", "ADMIN", "ROLE_ADMIN")
						.requestMatchers(HttpMethod.GET, "/api/promotions/active").permitAll()
						.requestMatchers(HttpMethod.GET, "/api/reviews/book/**").permitAll()
						.requestMatchers("/api/reviews/admin/**")
						.hasAnyAuthority("admin", "ROLE_admin", "ADMIN", "ROLE_ADMIN")
						.requestMatchers("/api/stock-receipts", "/api/stock-receipts/**")
						.hasAnyAuthority("admin", "ROLE_admin", "ADMIN", "ROLE_ADMIN")
						.requestMatchers("/api/statistics", "/api/statistics/**")
						.hasAnyAuthority("admin", "ROLE_admin", "ADMIN", "ROLE_ADMIN")
						.requestMatchers("/api/chat/admin/**")
						.hasAnyAuthority("admin", "ROLE_admin", "ADMIN", "ROLE_ADMIN")
						.requestMatchers("/api/chat/**")
						.authenticated()
						.requestMatchers("/api/promotions", "/api/promotions/**")
						.hasAnyAuthority("admin", "ROLE_admin", "ADMIN", "ROLE_ADMIN")
						.requestMatchers("/api/profile", "/api/profile/**").authenticated()
						.requestMatchers("/api/cart", "/api/cart/**").authenticated()
						.requestMatchers("/api/orders/vnpay-return", "/api/orders/payos-return").permitAll()
						.requestMatchers("/api/orders/admin/**")
						.hasAnyAuthority("admin", "ROLE_admin", "ADMIN", "ROLE_ADMIN")
						.requestMatchers("/api/orders/shipper/**")
						.hasAnyAuthority("shipper", "ROLE_shipper", "SHIPPER", "ROLE_SHIPPER")
						.requestMatchers("/api/orders", "/api/orders/**").authenticated()
						.anyRequest().authenticated())
				.oauth2Login(oauth2 -> oauth2
						.userInfoEndpoint(userInfo -> userInfo.userService(customOAuth2UserService))
						.successHandler(oAuth2SuccessHandler))
				// Xử lý lỗi 401 / 403 trả về JSON trực tiếp, không forward qua /error để tránh redirect nhầm sang Google OAuth2
				.exceptionHandling(exception -> exception
						.authenticationEntryPoint((request, response, authException) -> {
							response.setStatus(jakarta.servlet.http.HttpServletResponse.SC_UNAUTHORIZED);
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter().write("{\"message\":\"Phiên đăng nhập đã hết hạn hoặc bạn chưa đăng nhập!\"}");
						})
						.accessDeniedHandler((request, response, accessDeniedException) -> {
							response.setStatus(jakarta.servlet.http.HttpServletResponse.SC_FORBIDDEN);
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter().write("{\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
						}));

		http.addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

		return http.build();
	}

	@Bean
	public CorsConfigurationSource corsConfigurationSource() {
		CorsConfiguration configuration = new CorsConfiguration();
		configuration.setAllowedOrigins(Arrays.asList("http://localhost:5173"));
		configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS"));
		configuration.setAllowedHeaders(Arrays.asList("Authorization", "Content-Type"));
		configuration.setAllowCredentials(true);
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/**", configuration);
		return source;
	}
}