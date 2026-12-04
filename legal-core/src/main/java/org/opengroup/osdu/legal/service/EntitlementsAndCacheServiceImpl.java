// Copyright Ã‚Â© SLB
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package org.opengroup.osdu.legal.service;

import org.apache.http.HttpStatus;
import io.lettuce.core.RedisException;
import org.opengroup.osdu.core.common.cache.ICache;
import org.opengroup.osdu.core.common.entitlements.IEntitlementsFactory;
import org.opengroup.osdu.core.common.entitlements.IEntitlementsService;
import org.opengroup.osdu.core.common.http.HttpResponse;
import org.opengroup.osdu.core.common.logging.JaxRsDpsLog;
import org.opengroup.osdu.core.common.model.entitlements.EntitlementsException;
import org.opengroup.osdu.core.common.model.entitlements.Groups;
import org.opengroup.osdu.core.common.model.http.AppException;
import org.opengroup.osdu.core.common.model.http.DpsHeaders;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Service
public class EntitlementsAndCacheServiceImpl implements IEntitlementsExtensionService{
    private static final String GROUP_CACHE_KEY_PREFIX = "entitlement-groups:v2:";

    private static final String ERROR_REASON = "Access denied";
    private static final String ERROR_MSG = "The user is not authorized to perform this action";
    private static final String RATE_LIMIT_REASON = "Too many requests";
    private static final String RATE_LIMIT_MSG = "The entitlements service rate limit was exceeded";
    private static final String UNAVAILABLE_REASON = "Service unavailable";
    private static final String UNAVAILABLE_MSG = "The entitlements service is unavailable";

    @Autowired
    private IEntitlementsFactory factory;

    @Autowired
    private ICache<String, Groups> groupCache;

    @Autowired
    private JaxRsDpsLog logger;

    @Override
    public Groups getGroups(DpsHeaders headers) {
        String cacheKey = getGroupCacheKey(headers);
        Groups groups = null;
        try {
            groups = this.groupCache.get(cacheKey);
        } catch (RedisException ex) {
            this.logger.error(String.format("Error getting key %s from redis: %s", cacheKey, ex.getMessage()), ex);
        }

        if (groups == null) {
            IEntitlementsService service = this.factory.create(headers);
            try {
                groups = service.getGroups();
                this.groupCache.put(cacheKey, groups);
                this.logger.debug("Entitlements cache miss");
            } catch (EntitlementsException e) {
                HttpResponse response = e.getHttpResponse();
                this.logger.error(String.format("Error requesting entitlements service %s", response));
                throw toAppException(e, response);
            } catch (RedisException ex) {
                this.logger.error(String.format("Error putting key %s into redis: %s", cacheKey, ex.getMessage()), ex);
            }
        }

        return groups;
    }

    /**
     * Map entitlements failures without collapsing distinct client statuses into 401.
     * {@code 401}/{@code 403} pass through; {@code 429} stays rate-limited; other 4xx
     * (e.g. 400/404 from bad/missing auth context) still surface as 401. Downstream 5xx,
     * timeouts ({@code responseCode == 0}) and missing responses become 503.
     */
    private static AppException toAppException(EntitlementsException e, HttpResponse response) {
        int status = response == null ? 0 : response.getResponseCode();
        if (status == HttpStatus.SC_UNAUTHORIZED || status == HttpStatus.SC_FORBIDDEN) {
            return new AppException(status, ERROR_REASON, ERROR_MSG, e);
        }
        if (status == 429) {
            return new AppException(429, RATE_LIMIT_REASON, RATE_LIMIT_MSG, e);
        }
        if (status >= 400 && status < 500) {
            return new AppException(HttpStatus.SC_UNAUTHORIZED, ERROR_REASON, ERROR_MSG, e);
        }
        return new AppException(HttpStatus.SC_SERVICE_UNAVAILABLE, UNAVAILABLE_REASON, UNAVAILABLE_MSG, e);
    }

    protected static String getGroupCacheKey(DpsHeaders headers) {
        return groupCacheKey(headers.getPartitionIdWithFallbackToAccountId(), headers.getAuthorization());
    }

    // Fields are length-prefixed so a value containing the separator can't shift into the next field.
    static String groupCacheKey(String... fields) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        for (String field : fields) {
            byte[] bytes = field == null ? null : field.getBytes(StandardCharsets.UTF_8);
            digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes == null ? -1 : bytes.length).array());
            if (bytes != null) {
                digest.update(bytes);
            }
        }
        return GROUP_CACHE_KEY_PREFIX + HexFormat.of().formatHex(digest.digest());
    }

}
