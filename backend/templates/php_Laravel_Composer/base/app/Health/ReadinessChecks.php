<?php

namespace App\Health;

use Throwable;

final class ReadinessChecks
{
    /**
     * @param  array<string, callable(): mixed>  $checks
     */
    public function __construct(private readonly array $checks)
    {
    }

    /**
     * @return array{healthy: bool, dependencies: array<string, string>}
     */
    public function run(): array
    {
        $dependencies = [];
        $healthy = true;
        foreach ($this->checks as $name => $check) {
            try {
                $check();
                $dependencies[$name] = 'UP';
            } catch (Throwable $error) {
                $healthy = false;
                $dependencies[$name] = $error->getMessage() ?: $error::class;
            }
        }

        return ['healthy' => $healthy, 'dependencies' => $dependencies];
    }
}
