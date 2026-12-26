import { expect, test, type Browser, type Page } from '@playwright/test'

async function player(browser: Browser, name: string) {
  const page = await (await browser.newContext()).newPage()
  await page.goto('/')
  await page.getByLabel('Your name').fill(name)
  return page
}

async function playOneMove(page: Page) {
  await expect(page.getByText('Your move')).toBeVisible()
  await page.locator('.square.movable').first().click()
  while ((await page.locator('.square.target').count()) > 0) {
    await page.locator('.square.target').first().click()
  }
}

test('two players play, one reloads the page, one resigns', async ({ browser }) => {
  const alice = await player(browser, 'Alice')
  await alice.getByRole('button', { name: 'Play' }).click()
  const gameId = (await alice.getByTestId('game-id').textContent())!
  expect(gameId).toMatch(/^[A-Z2-9]{6}$/)

  const bob = await player(browser, 'Bob')
  await bob.getByLabel('Game ID').fill(gameId)
  await bob.getByRole('button', { name: 'Join' }).click()

  await expect(alice.getByText('you play white')).toBeVisible()
  await expect(bob.getByText('you play black')).toBeVisible()
  await expect(bob.getByText("Opponent's move")).toBeVisible()
  await expect(bob.locator('.square.movable')).toHaveCount(0)

  for (let i = 0; i < 3; i++) {
    await playOneMove(alice)
    await playOneMove(bob)
  }

  await bob.reload()
  await expect(bob.getByText('you play black')).toBeVisible()
  await expect(bob.getByText("Opponent's move")).toBeVisible()
  const board = (page: Page) => page.locator('.board .piece').evaluateAll((pieces) =>
    pieces.map((piece) => `${piece.parentElement!.dataset.square}${piece.className}`).sort().join())
  expect(await board(bob)).toBe(await board(alice))

  await playOneMove(alice)
  bob.once('dialog', (dialog) => dialog.accept())
  await bob.getByRole('button', { name: 'Resign' }).click()

  await expect(alice.getByTestId('result')).toHaveText('You won! Your opponent resigned.')
  await expect(bob.getByTestId('result')).toHaveText('You lost. You resigned.')
})

test('a draw offer is accepted, and the side to move sees its clock', async ({ browser }) => {
  const alice = await player(browser, 'Alice')
  await alice.getByRole('button', { name: 'Play' }).click()
  const gameId = (await alice.getByTestId('game-id').textContent())!
  const bob = await player(browser, 'Bob')
  await bob.getByLabel('Game ID').fill(gameId)
  await bob.getByRole('button', { name: 'Join' }).click()

  await expect(alice.getByTestId('clock')).toHaveText(/^\d+:\d\d$/)
  await alice.getByRole('button', { name: 'Offer draw' }).click()
  await expect(alice.getByText('Draw offered')).toBeVisible()
  await expect(bob.getByText('Your opponent offers a draw')).toBeVisible()
  await bob.getByRole('button', { name: 'Accept draw' }).click()

  await expect(alice.getByTestId('result')).toHaveText('Draw. Both players agreed.')
  await expect(bob.getByTestId('result')).toHaveText('Draw. Both players agreed.')
})

test('joining an unknown game shows the error', async ({ browser }) => {
  const carol = await player(browser, 'Carol')
  await carol.getByLabel('Game ID').fill('ZZZZZZ')
  await carol.getByRole('button', { name: 'Join' }).click()
  await expect(carol.getByRole('alert')).toBeVisible()
  await expect(carol.getByRole('button', { name: 'Join' })).toBeVisible()
})
