import { Component, type ReactNode } from 'react'
import type { Api } from '../data/types'
import type { Texts } from '../texts/en'
import { Empty } from './parts'

/** Before the first answer. It fades in late, so a quick server never shows it. */
export const Loading = ({ texts }: { texts: Texts }) => (
  <p className="alone loading" role="status">
    {texts.loading}
  </p>
)

export const Lost = ({ texts, onAgain }: { texts: Texts; onAgain: () => void }) => (
  <div className="alone" role="alert">
    <Empty icon="dns" title={texts.lostTitle} body={texts.lostBody}>
      <button type="button" className="tonal" onClick={onAgain}>
        {texts.again}
      </button>
    </Empty>
  </div>
)

/** Around a page: when there's no answer to show, it says so, and tries again with whatever is new. */
export class Unlucky extends Component<
  { texts: Texts; api: Api; isLost: boolean; children: ReactNode },
  { hasFailed: boolean }
> {
  override state = { hasFailed: false }

  static getDerivedStateFromError() {
    return { hasFailed: true }
  }

  override componentDidUpdate(before: { api: Api; isLost: boolean }) {
    const isBack = before.isLost && !this.props.isLost
    if (this.state.hasFailed && (isBack || before.api !== this.props.api)) this.again()
  }

  again = () => this.setState({ hasFailed: false })

  override render() {
    const { texts, isLost, children } = this.props
    if (!this.state.hasFailed) return children
    if (isLost) return <Lost texts={texts} onAgain={this.again} />
    return (
      <div className="alone" role="alert">
        <Empty icon="warning" title={texts.brokenTitle} body={texts.brokenBody}>
          <button type="button" className="tonal" onClick={this.again}>
            {texts.again}
          </button>
        </Empty>
      </div>
    )
  }
}
