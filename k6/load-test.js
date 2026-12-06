import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate } from 'k6/metrics';

const conflictRate = new Rate('order_conflict_rate');

// 409 is an expected business outcome here, not a failure of the request
http.setResponseCallback(http.expectedStatuses({ min: 200, max: 299 }, 409));

const BASE = __ENV.BASE_URL || 'http://localhost:8080';
const TOKEN_URL = __ENV.TOKEN_URL
    || 'http://localhost:8081/realms/orders/protocol/openid-connect/token';

export const options = {
    stages: [
        { duration: '20s', target: 10 }, // ramp up to 10 virtual users
        { duration: '60s', target: 10 }, // hold
        { duration: '10s', target: 0 },  // ramp down
    ],
    thresholds: {
        http_req_failed: ['rate<0.01'],    // less than 1% errors
        http_req_duration: ['p(95)<500'],  // 95% of requests under 500 ms
        order_conflict_rate: ['rate<0.1'], // under 10% of order requests may conflict
    },
};

function authParams(token) {
    return {
        headers: {
            Authorization: `Bearer ${token}`,
            'Content-Type': 'application/json',
        },
    };
}

// Runs once before the test: get a token and create a customer to work with.
// Whole test is ~90 s, so one token (valid 300 s) is enough.
export function setup() {
    const tokenRes = http.post(TOKEN_URL, {
        grant_type: 'password',
        client_id: __ENV.CLIENT_ID,
        username: __ENV.KC_USER,
        password: __ENV.KC_PASSWORD,
    });
    check(tokenRes, { 'got token': (r) => r.status === 200 });
    const token = tokenRes.json('access_token');

    const customerRes = http.post(
        `${BASE}/customers`,
        JSON.stringify({ email: `k6-${Date.now()}@example.com`, name: 'k6 user' }),
        authParams(token),
    );
    check(customerRes, { 'customer created': (r) => r.status === 201 });

    return { token, customerId: customerRes.json('id') };
}

// Runs in a loop for every virtual user.
export default function (data) {
    const params = authParams(data.token);
    const dice = Math.random();

    if (dice < 0.6) {
        const res = http.get(`${BASE}/customers/${data.customerId}`, params);
        check(res, { 'get customer 200': (r) => r.status === 200 });
    } else if (dice < 0.8) {
        const res = http.get(
            `${BASE}/customers/${data.customerId}/orders?size=10&sort=createdAt,desc`, params);
        check(res, { 'list orders 200': (r) => r.status === 200 });
    } else {
        const body = JSON.stringify({
            customerId: data.customerId,
            orderItems: [{ productName: 'Mysz', quantity: 1, unitPrice: 89.5 }],
        });
        const res = http.post(`${BASE}/orders`, body, params);
        check(res, { 'order 201 or 409': (r) => r.status === 201 || r.status === 409 });
        conflictRate.add(res.status === 409);
    }
    sleep(0.2);
}