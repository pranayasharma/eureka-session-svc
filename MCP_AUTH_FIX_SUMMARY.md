# MCP Server Authentication Fix

## Problem
MCP server was failing to connect with error "MCP protocol error" when calling `/api-keys/me` endpoint. The logs showed:
- Requests to `/api-keys/me` were redirecting to `/error`
- "Broken pipe" exceptions (AsyncRequestNotUsableException)
- Authentication was being skipped for endpoints without `{orgId}` in path

## Root Causes
1. **OrgAuthInterceptor** was skipping authentication entirely for endpoints without `{orgId}` path variable
2. **ApiKeyController** had incorrect mapping - `/api-keys/me` was nested under `/orgs/{orgId}/api-keys` class-level mapping
3. Controller was re-validating the API key instead of using interceptor results

## Solution

### 1. Updated OrgAuthInterceptor.java
Changed authentication logic to validate API keys even when `{orgId}` is not in the path:

```java
// OLD: Skip auth if no orgId in path
if (pathVars == null || !pathVars.containsKey("orgId")) {
    return true;
}

// NEW: Only skip if no Authorization header AND no orgId
String authHeader = request.getHeader("Authorization");
if (authHeader == null || !authHeader.startsWith("Bearer ")) {
    if (pathVars == null || !pathVars.containsKey("orgId")) {
        return true;  // Allow /health without auth
    }
    response.sendError(401, "Authorization header required");
    return false;
}
```

Made org isolation checks conditional:
```java
// Check orgId only if present in path
String pathOrgId = pathVars != null ? pathVars.get("orgId") : null;
if (pathOrgId != null && !ctx.orgId().equals(pathOrgId)) {
    // Reject org mismatch
}
```

### 2. Fixed ApiKeyController.java
Removed class-level `@RequestMapping` and updated endpoint mappings:

```java
// OLD
@RestController
@RequestMapping("/orgs/{orgId}/api-keys")
public class ApiKeyController {
    @GetMapping("/api-keys/me")  // Would map to /orgs/{orgId}/api-keys/api-keys/me
    
// NEW
@RestController
public class ApiKeyController {
    @GetMapping("/api-keys/me")  // Maps to /api-keys/me
    @PostMapping("/orgs/{orgId}/api-keys")
    @GetMapping("/orgs/{orgId}/api-keys")
    @DeleteMapping("/orgs/{orgId}/api-keys/{keyId}")
```

Simplified `/api-keys/me` handler to use interceptor results:
```java
// OLD: Re-validate API key
String rawToken = authHeader.substring(7);
return validationService.validate(rawToken)
    .map(ctx -> ResponseEntity.ok(...))

// NEW: Use request attributes set by interceptor
String effectiveOrgId = (String) request.getAttribute("effectiveOrgId");
String userId = (String) request.getAttribute("jwtSub");
String teamId = (String) request.getAttribute("effectiveTeamId");
String projectId = (String) request.getAttribute("apiKeyProjectId");
return ResponseEntity.ok(new ApiKeyContextResponse(userId, effectiveOrgId, teamId, projectId));
```

## Flow After Fix
1. MCP server sends: `GET /api-keys/me` with `Authorization: Bearer euk_live_...`
2. OrgAuthInterceptor validates API key (no orgId required)
3. Interceptor sets request attributes: `effectiveOrgId`, `jwtSub`, `effectiveTeamId`, `apiKeyProjectId`
4. ApiKeyController reads attributes and returns context
5. MCP server receives org/team/user info and can make subsequent requests

## Files Modified
- `src/main/java/com/eureka/session/interceptor/OrgAuthInterceptor.java`
- `src/main/java/com/eureka/session/controller/ApiKeyController.java`

## Testing
MCP server should now successfully connect using the API key from dashboard without knowing orgId upfront.

## Date
2026-03-10
