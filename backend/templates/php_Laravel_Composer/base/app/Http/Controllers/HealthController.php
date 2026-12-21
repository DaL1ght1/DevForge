<?php

namespace App\Http\Controllers;

use App\Health\ReadinessChecks;
use Illuminate\Http\JsonResponse;

final class HealthController
{
    public function live(): JsonResponse
    {
        return response()->json(['status' => 'UP']);
    }

    public function ready(ReadinessChecks $checks): JsonResponse
    {
        $result = $checks->run();

        return response()->json(
            ['status' => $result['healthy'] ? 'UP' : 'DOWN', 'dependencies' => $result['dependencies']],
            $result['healthy'] ? 200 : 503,
        );
    }
}
