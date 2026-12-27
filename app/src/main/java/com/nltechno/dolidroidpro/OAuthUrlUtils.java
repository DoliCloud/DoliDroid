package com.nltechno.dolidroidpro;

import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;

/**
 * URL checks used by the OAuth handoff and the WebView origin boundary.
 */
final class OAuthUrlUtils {

	private static final char[] HEX = "0123456789abcdef".toCharArray();
	private static final SecureRandom RANDOM = new SecureRandom();

	private OAuthUrlUtils() {
	}

	static String generateOAuthStateNonce() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		StringBuilder nonce = new StringBuilder(64);
		for (byte value : bytes) {
			int unsigned = value & 0xff;
			nonce.append(HEX[unsigned >>> 4]);
			nonce.append(HEX[unsigned & 0x0f]);
		}
		return nonce.toString();
	}

	static boolean isValidOAuthStateNonce(String nonce) {
		if (nonce == null || nonce.length() != 64) {
			return false;
		}
		for (int i = 0; i < nonce.length(); i++) {
			char c = nonce.charAt(i);
			if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Return a stable identifier for a configured URL, including its user info.
	 */
	static String getConfigurationId(String url) {
		URI uri = parse(url);
		if (uri == null || !isHttpScheme(uri) || uri.getRawQuery() != null || uri.getRawFragment() != null) {
			return null;
		}
		Authority configuredAuthority = authority(uri);
		if (configuredAuthority == null) {
			return null;
		}
		String userInfo = uri.getUserInfo();
		String normalized = uri.getScheme().toLowerCase(Locale.ROOT) + "\n"
				+ (userInfo == null ? "" : "user:" + userInfo) + "\n"
				+ configuredAuthority.host + "\n"
				+ effectivePort(uri, configuredAuthority.port) + "\n"
				+ normalizedPath(uri);
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.UTF_8));
			StringBuilder identifier = new StringBuilder(64);
			for (byte value : hash) {
				int unsigned = value & 0xff;
				identifier.append(HEX[unsigned >>> 4]);
				identifier.append(HEX[unsigned & 0x0f]);
			}
			return identifier.toString();
		} catch (Exception e) {
			return null;
		}
	}

	static boolean isGoogleOAuthAuthorizationUrl(String url) {
		URI uri = parse(url);
		if (uri == null) {
			return false;
		}
		String path = uri.getRawPath();
		return (isSameOrigin(url, "https://accounts.google.com") || isSameOrigin(url, "https://accounts.youtube.com"))
				&& ("/o/oauth2/auth".equals(path) || "/o/oauth2/v2/auth".equals(path));
	}

	/**
	 * Add the app nonce to a mobile login state without changing other parameters.
	 */
	static String addOAuthStateNonce(String url, String nonce) {
		if (!isValidOAuthStateNonce(nonce) || !isGoogleOAuthAuthorizationUrl(url)) {
			return null;
		}
		URI uri = parse(url);
		if (uri == null || uri.getRawQuery() == null) {
			return null;
		}
		int queryStart = url.indexOf('?');
		if (queryStart < 0) {
			return null;
		}
		try {
			String[] parameters = uri.getRawQuery().split("&", -1);
			StringBuilder query = new StringBuilder();
			boolean found = false;
			for (int i = 0; i < parameters.length; i++) {
				if (i > 0) {
					query.append('&');
				}
				String parameter = parameters[i];
				int equals = parameter.indexOf('=');
				String rawName = equals >= 0 ? parameter.substring(0, equals) : parameter;
				if (!"state".equals(URLDecoder.decode(rawName, "UTF-8"))) {
					query.append(parameter);
					continue;
				}
				if (found || equals < 0) {
					return null;
				}
				found = true;
				String state = URLDecoder.decode(parameter.substring(equals + 1), "UTF-8");
				if (!state.startsWith("forlogin-") || !state.endsWith("-mobileapp") || state.indexOf('~') >= 0) {
					return null;
				}
				query.append(parameter.substring(0, equals + 1));
				query.append(URLEncoder.encode(state + "~" + nonce, "UTF-8"));
			}
			if (!found) {
				return null;
			}
			int fragmentStart = url.indexOf('#', queryStart);
			int queryEnd = fragmentStart >= 0 ? fragmentStart : url.length();
			return url.substring(0, queryStart + 1) + query + url.substring(queryEnd);
		} catch (Exception e) {
			return null;
		}
	}

	static boolean isValidHandoffToken(String token) {
		if (token == null || token.isEmpty() || token.length() > 256) {
			return false;
		}
		for (int i = 0; i < token.length(); i++) {
			char c = token.charAt(i);
			if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_')) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Return true when a supplied handoff URL identifies the configured instance.
	 * User info is allowed only in the configured URL, never in the deep link.
	 */
	static boolean isSameInstance(String configuredUrl, String suppliedUrl) {
		URI configured = parse(configuredUrl);
		URI supplied = parse(suppliedUrl);
		if (configured == null || supplied == null) {
			return false;
		}
		Authority configuredAuthority = authority(configured);
		Authority suppliedAuthority = authority(supplied);
		if (configuredAuthority == null || suppliedAuthority == null || suppliedAuthority.userInfo != null
				|| supplied.getRawQuery() != null || supplied.getRawFragment() != null
				|| configured.getRawQuery() != null || configured.getRawFragment() != null) {
			return false;
		}
		return hasSameOrigin(configured, supplied) && normalizedPath(configured).equals(normalizedPath(supplied));
	}

	/**
	 * Compare parsed scheme, host and effective port rather than URL prefixes.
	 */
	static boolean isSameOrigin(String url, String configuredUrl) {
		URI candidate = parse(url);
		URI configured = parse(configuredUrl);
		return candidate != null && configured != null && hasSameOrigin(candidate, configured);
	}

	/**
	 * Resolve a relative HTTP URL and require the same origin as the base URL.
	 */
	static String resolveSameOriginHttpUrl(String baseUrl, String suppliedUrl) {
		String suppliedValue = suppliedUrl == null ? "" : suppliedUrl.trim();
		URI base = parse(baseUrl);
		if (base == null || suppliedValue.isEmpty() || !isHttpScheme(base)) {
			return null;
		}
		try {
			URI supplied = new URI(suppliedValue);
			if (supplied.isAbsolute() || supplied.getRawAuthority() != null || supplied.getRawFragment() != null) {
				return null;
			}
			URI resolved = base.resolve(supplied);
			return isHttpScheme(resolved) && hasSameOrigin(base, resolved) ? resolved.toString() : null;
		} catch (URISyntaxException e) {
			return null;
		}
	}

	static String removeUserInfo(String url) {
		if (url == null) {
			return null;
		}
		int schemeEnd = url.indexOf("://");
		if (schemeEnd < 0) {
			return url;
		}
		int authorityStart = schemeEnd + 3;
		int authorityEnd = url.length();
		for (char delimiter : new char[] {'/', '?', '#'}) {
			int position = url.indexOf(delimiter, authorityStart);
			if (position >= 0) {
				authorityEnd = Math.min(authorityEnd, position);
			}
		}
		int userInfoEnd = url.lastIndexOf('@', authorityEnd - 1);
		if (userInfoEnd >= authorityStart) {
			return url.substring(0, authorityStart) + url.substring(userInfoEnd + 1);
		}
		return url;
	}

	static String toLogSafeUrl(String url) {
		String safeUrl = removeUserInfo(url);
		if (safeUrl == null) {
			return null;
		}
		int queryStart = safeUrl.indexOf('?');
		int fragmentStart = safeUrl.indexOf('#');
		int end = safeUrl.length();
		if (queryStart >= 0) {
			end = Math.min(end, queryStart);
		}
		if (fragmentStart >= 0) {
			end = Math.min(end, fragmentStart);
		}
		return safeUrl.substring(0, end).replace("\r", "").replace("\n", "").replace("\t", "");
	}

	private static boolean hasSameOrigin(URI first, URI second) {
		if (!isHttpScheme(first) || !isHttpScheme(second)) {
			return false;
		}
		Authority firstAuthority = authority(first);
		Authority secondAuthority = authority(second);
		if (firstAuthority == null || secondAuthority == null) {
			return false;
		}
		return firstAuthority.host.equals(secondAuthority.host)
				&& first.getScheme().equalsIgnoreCase(second.getScheme())
				&& effectivePort(first, firstAuthority.port) == effectivePort(second, secondAuthority.port);
	}

	private static boolean isHttpScheme(URI uri) {
		return "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
	}

	private static int effectivePort(URI uri, int port) {
		if (port >= 0) {
			return port;
		}
		if ("http".equalsIgnoreCase(uri.getScheme())) {
			return 80;
		}
		if ("https".equalsIgnoreCase(uri.getScheme())) {
			return 443;
		}
		return -1;
	}

	private static String normalizedPath(URI uri) {
		String path = uri.getRawPath();
		if (path == null || path.isEmpty()) {
			return "/";
		}
		while (path.length() > 1 && path.endsWith("/")) {
			path = path.substring(0, path.length() - 1);
		}
		return path;
	}

	private static Authority authority(URI uri) {
		String rawAuthority = uri.getRawAuthority();
		if (rawAuthority == null || rawAuthority.isEmpty()) {
			return null;
		}
		int userInfoEnd = rawAuthority.lastIndexOf('@');
		String userInfo = userInfoEnd >= 0 ? rawAuthority.substring(0, userInfoEnd) : null;
		String hostPort = userInfoEnd >= 0 ? rawAuthority.substring(userInfoEnd + 1) : rawAuthority;
		String host;
		int port = -1;
		if (hostPort.startsWith("[")) {
			int closingBracket = hostPort.indexOf(']');
			if (closingBracket < 0) {
				return null;
			}
			host = hostPort.substring(0, closingBracket + 1);
			String remainder = hostPort.substring(closingBracket + 1);
			if (!remainder.isEmpty()) {
				if (!remainder.startsWith(":")) {
					return null;
				}
				port = parsePort(remainder.substring(1));
			}
		} else {
			int portSeparator = hostPort.lastIndexOf(':');
			if (portSeparator >= 0) {
				host = hostPort.substring(0, portSeparator);
				port = parsePort(hostPort.substring(portSeparator + 1));
			} else {
				host = hostPort;
			}
		}
		host = normalizeHost(host);
		if (host == null || port == -2) {
			return null;
		}
		return new Authority(host, port, userInfo);
	}

	private static int parsePort(String value) {
		if (value.isEmpty()) {
			return -2;
		}
		for (int i = 0; i < value.length(); i++) {
			if (value.charAt(i) < '0' || value.charAt(i) > '9') {
				return -2;
			}
		}
		try {
			int port = Integer.parseInt(value);
			return port >= 1 && port <= 65535 ? port : -2;
		} catch (NumberFormatException e) {
			return -2;
		}
	}

	private static String normalizeHost(String host) {
		if (host == null || host.isEmpty()) {
			return null;
		}
		if (host.startsWith("[") && host.endsWith("]") && host.length() > 2) {
			return host.indexOf(':') > 0 ? host.toLowerCase(Locale.ROOT) : null;
		}
		try {
			String asciiHost = IDN.toASCII(host).toLowerCase(Locale.ROOT);
			if (asciiHost.isEmpty() || asciiHost.startsWith(".") || asciiHost.endsWith(".") || asciiHost.contains("..")) {
				return null;
			}
			for (int i = 0; i < asciiHost.length(); i++) {
				char c = asciiHost.charAt(i);
				if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.')) {
					return null;
				}
			}
			return asciiHost;
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	private static URI parse(String url) {
		if (url == null) {
			return null;
		}
		try {
			return new URI(url);
		} catch (URISyntaxException e) {
			return null;
		}
	}

	private static final class Authority {
		private final String host;
		private final int port;
		private final String userInfo;

		private Authority(String host, int port, String userInfo) {
			this.host = host;
			this.port = port;
			this.userInfo = userInfo;
		}
	}
}
