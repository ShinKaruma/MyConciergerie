<?php

declare(strict_types=1);

$root = getenv('CONCIERWAY_E2E_ROOT');
$backend = getenv('CONCIERWAY_E2E_BACKEND');
if (!$root || !$backend) {
    throw new RuntimeException('Fixture directories missing.');
}
$settings = json_decode(file_get_contents($root.'/fixture.json'), true, flags: JSON_THROW_ON_ERROR);
$db = parse_url($settings['DATABASE_URL']);
if (($db['host'] ?? null) !== '127.0.0.1' || ($db['path'] ?? null) !== '/concierway_e2e'
    || ($db['port'] ?? null) !== 55431 || $settings['APP_ENV'] !== 'test'
    || $settings['MAILER_DSN'] !== 'null://null') {
    throw new RuntimeException('Non-fixture configuration refused.');
}
foreach ($settings as $key => $value) {
    if ($key !== 'FIXTURE_PASSWORD') $_SERVER[$key] = $_ENV[$key] = $value;
}
require $backend.'/vendor/autoload.php';

final class ConcierwayFixtureKernel extends App\Kernel {
    public function getProjectDir(): string { return getenv('CONCIERWAY_E2E_BACKEND'); }
    public function getCacheDir(): string { return getenv('CONCIERWAY_E2E_ROOT').'/symfony-cache'; }
    public function getLogDir(): string { return getenv('CONCIERWAY_E2E_ROOT').'/symfony-logs'; }
}

$kernel = new ConcierwayFixtureKernel('test', true);

if (PHP_SAPI === 'cli') {
    $key = openssl_pkey_new(['private_key_bits' => 2048, 'private_key_type' => OPENSSL_KEYTYPE_RSA]);
    if ($key === false || !openssl_pkey_export($key, $private, $settings['JWT_PASSPHRASE'])) {
        throw new RuntimeException('Temporary test key generation failed.');
    }
    file_put_contents($settings['JWT_SECRET_KEY'], $private);
    file_put_contents($settings['JWT_PUBLIC_KEY'], openssl_pkey_get_details($key)['key']);
    $kernel->boot();
    $em = $kernel->getContainer()->get('doctrine')->getManager();
    if ($em->getConnection()->createSchemaManager()->listTableNames() !== []) {
        throw new RuntimeException('Expected an empty fixture database.');
    }
    (new Doctrine\ORM\Tools\SchemaTool($em))->createSchema($em->getMetadataFactory()->getAllMetadata());
    $a = (new App\Entity\Conciergerie())->setNom('Agence Azur Test')->setCodeSynchro('AZ110');
    $b = (new App\Entity\Conciergerie())->setNom('Agence Sable Test')->setCodeSynchro('SB110');
    $a->professionalEmail = 'accueil@azur.example.test';
    $a->professionalPhone = '0100000110';
    foreach ([$a, $b] as $agency) $em->persist($agency);
    $hash = password_hash($settings['FIXTURE_PASSWORD'], PASSWORD_BCRYPT, ['cost' => 4]);
    foreach ([
        [$a, 'camille', 'Dural', 'Camille', 'CONCIERGE'],
        [$a, 'mila', 'Roche', 'Mila', 'CONCIERGE'],
        [$a, 'lea', 'Nord', 'Lea', 'PROPRIETAIRE'],
        [$b, 'sam', 'Sable', 'Sam', 'CONCIERGE'],
        [$b, 'noor', 'Sable', 'Noor', 'PROPRIETAIRE'],
    ] as [$agency, $account, $last, $first, $type]) {
        $user = (new App\Entity\User())->setConciergerie($agency)->setRoles(['ROLE_USER'])->setType($type)
            ->setNom($last)->setPrenom($first)->setEmail($account.'@e2e.example.test')->setTelephone('0600000110')
            ->setPassword($hash);
        $em->persist($user);
        if ($type === 'CONCIERGE') {
            if ($account === 'mila') {
                $user->professionalEmail = 'mila@office.example.test';
                $user->professionalPhone = '0100000112';
            }
            $em->persist((new App\Entity\Concierge())->setUser($user));
        } else {
            $owner = (new App\Entity\Proprietaire())->setUser($user)->setCouleur('#6750A4');
            $em->persist($owner);
            $em->persist((new App\Entity\Appartement())->setNom($agency === $a ? 'Appartement Azur' : 'Appartement Sable')
                ->setLieu('Rue Test')->setNumero('5')->setCodePorte('')->setCodeCle('')->setNbKitDispo(1)->setProprietaire($owner));
        }
    }
    $em->persist(new App\Entity\PlatformAdmin('admin@e2e.example.test', $hash));
    $em->flush();
    echo "Deux agences et comptes fictifs prêts.\n";
    exit;
}

// Handle the real Symfony request with a null mail transport and record delivered test messages.
$request = Symfony\Component\HttpFoundation\Request::createFromGlobals();
$response = $kernel->handle($request);
$response->send();
$kernel->terminate($request, $response);
$mailer = $kernel->getContainer()->get('test.service_container')->get('mailer.message_logger_listener');
foreach ($mailer->getEvents()->getEvents() as $event) {
    $message = $event->getMessage();
    if ($message instanceof Symfony\Component\Mime\Email) {
        $recipients = array_map(static fn ($address) => $address->getAddress(), $message->getTo());
        file_put_contents($root.'/mail.jsonl', json_encode([
            'to' => $recipients, 'subject' => $message->getSubject(), 'body' => $message->getTextBody(),
        ], JSON_THROW_ON_ERROR).PHP_EOL, FILE_APPEND | LOCK_EX);
    }
}
file_put_contents($root.'/http.jsonl', json_encode([
    'method' => $request->getMethod(),
    'path' => preg_replace('~(/compte/action/)[a-f0-9]{64}~', '$1[token]', $request->getPathInfo()),
    'status' => $response->getStatusCode(),
    'replayed' => $response->headers->get('Idempotency-Replayed'),
], JSON_THROW_ON_ERROR).PHP_EOL, FILE_APPEND | LOCK_EX);
